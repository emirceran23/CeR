#include <android/log.h>
#include <jni.h>
#include <string>
#include <vector>
#include <unistd.h>

#include "llama.h"
#include "common.h"
#include "sampling.h"
#include "ggml-backend.h"

#define TAG "CeR_Native"
#define LOGi(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGe(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define LOGd(...) __android_log_print(ANDROID_LOG_DEBUG, TAG, __VA_ARGS__)

// Llama log callback to Android
static void llama_android_log_callback(ggml_log_level level, const char * text, void * user_data) {
    (void)user_data;
    switch (level) {
        case GGML_LOG_LEVEL_ERROR: LOGe("[llama] %s", text); break;
        case GGML_LOG_LEVEL_WARN:  LOGi("[llama] %s", text); break;
        default:                   LOGd("[llama] %s", text); break;
    }
}

// Constants
constexpr int BATCH_SIZE = 512;
constexpr int CONTEXT_SIZE = 2048;
constexpr int N_THREADS = 4;

// Global state
static llama_model   * g_model   = nullptr;
static llama_context * g_context = nullptr;
static llama_batch     g_batch;
static common_sampler* g_sampler = nullptr;
static bool g_initialized = false;
static int  g_n_past = 0; // Track total tokens processed

// Helper
std::string jstring2string(JNIEnv *env, jstring jStr) {
    if (!jStr) return "";
    const char *cstr = env->GetStringUTFChars(jStr, nullptr);
    std::string str(cstr);
    env->ReleaseStringUTFChars(jStr, cstr);
    return str;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_cer_LlamaService_loadModel(JNIEnv* env, jobject, jstring modelPath) {
    std::string path = jstring2string(env, modelPath);
    LOGi("Loading model from: %s", path.c_str());

    // One-time initialization
    if (!g_initialized) {
        llama_log_set(llama_android_log_callback, nullptr);
        ggml_backend_load_all();
        llama_backend_init();
        g_initialized = true;
        LOGi("Backend initialized");
    }

    // Clean up previous model
    if (g_model) {
        if (g_sampler) { common_sampler_free(g_sampler); g_sampler = nullptr; }
        if (g_context) { llama_batch_free(g_batch); llama_free(g_context); g_context = nullptr; }
        llama_model_free(g_model);
        g_model = nullptr;
        g_n_past = 0;
    }

    // Load model
    llama_model_params model_params = llama_model_default_params();
    g_model = llama_model_load_from_file(path.c_str(), model_params);
    if (!g_model) {
        LOGe("Failed to load model");
        return -1;
    }
    LOGi("Model loaded");

    // Create context
    int n_threads = std::min(N_THREADS, (int)sysconf(_SC_NPROCESSORS_ONLN) - 1);
    if (n_threads < 1) n_threads = 1;
    
    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx = CONTEXT_SIZE;
    ctx_params.n_batch = BATCH_SIZE;
    ctx_params.n_ubatch = BATCH_SIZE;
    ctx_params.n_threads = n_threads;
    ctx_params.n_threads_batch = n_threads;

    LOGi("Creating context: n_ctx=%d, n_batch=%d, n_threads=%d", 
         ctx_params.n_ctx, ctx_params.n_batch, n_threads);

    g_context = llama_init_from_model(g_model, ctx_params);
    if (!g_context) {
        LOGe("Failed to create context");
        llama_model_free(g_model);
        g_model = nullptr;
        return -1;
    }
    LOGi("Context created");

    // Initialize batch
    g_batch = llama_batch_init(BATCH_SIZE, 0, 1);

    // Initialize sampler
    common_params_sampling sparams;
    sparams.temp = 0.7f;
    g_sampler = common_sampler_init(g_model, sparams);
    if (!g_sampler) {
        LOGe("Failed to create sampler");
        return -1;
    }
    
    g_n_past = 0;
    LOGi("Model ready!");
    return 0;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_cer_LlamaService_generate(JNIEnv* env, jobject, jstring prompt) {
    if (!g_model || !g_context || !g_sampler) {
        return env->NewStringUTF("Error: Model not loaded");
    }

    std::string promptStr = jstring2string(env, prompt);
    LOGi("Generate prompt: %zu chars, g_n_past=%d", promptStr.length(), g_n_past);

    // NOTE: We do NOT clear global context here to allow history retention.
    // Reset sampler for new generation turn, but keep context
    common_sampler_reset(g_sampler);

    // Tokenize
    std::vector<llama_token> tokens = common_tokenize(g_context, promptStr, true);
    LOGi("Tokenized: %zu tokens", tokens.size());

    if (tokens.empty()) {
        return env->NewStringUTF("Error: Tokenization failed");
    }

    // Decode input tokens in batches
    LOGi("Decoding input...");
    for (size_t i = 0; i < tokens.size(); i += BATCH_SIZE) {
        size_t batch_size = std::min((size_t)BATCH_SIZE, tokens.size() - i);
        common_batch_clear(g_batch);
        
        for (size_t j = 0; j < batch_size; j++) {
            bool is_last = (i + j == tokens.size() - 1);
            // Use g_n_past + index as the position
            common_batch_add(g_batch, tokens[i + j], g_n_past, {0}, is_last);
            g_n_past++;
        }

        if (llama_decode(g_context, g_batch) != 0) {
            LOGe("Decode failed at batch %zu", i);
            return env->NewStringUTF("Error: Decode failed");
        }
    }
    LOGi("Input decoded. New g_n_past=%d", g_n_past);

    // Generate
    std::string response;
    // n_cur was unused in previous loop logic, now we use global state
    int n_predict = 64;

    LOGi("Generating %d tokens...", n_predict);
    for (int i = 0; i < n_predict; i++) {
        llama_token new_token = common_sampler_sample(g_sampler, g_context, -1);
        common_sampler_accept(g_sampler, new_token, true);

        if (llama_vocab_is_eog(llama_model_get_vocab(g_model), new_token)) {
            LOGi("EOG at token %d", i);
            break;
        }

        std::string piece = common_token_to_piece(g_context, new_token);
        response += piece;
        LOGd("Token %d: '%s'", i, piece.c_str());

        common_batch_clear(g_batch);
        common_batch_add(g_batch, new_token, g_n_past, {0}, true);
        g_n_past++;
        
        if (llama_decode(g_context, g_batch) != 0) {
            LOGe("Decode failed at generation %d", i);
            break;
        }
    }

    LOGi("Generated: %zu chars, Final g_n_past=%d", response.length(), g_n_past);
    return env->NewStringUTF(response.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_cer_LlamaService_resetContext(JNIEnv*, jobject) {
    if (g_context) {
        llama_memory_clear(llama_get_memory(g_context), false);
        g_n_past = 0;
        LOGi("Context reset (KV cache cleared)");
    }
    if (g_sampler) {
        common_sampler_reset(g_sampler);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_cer_LlamaService_freeModel(JNIEnv*, jobject) {
    if (g_sampler) { common_sampler_free(g_sampler); g_sampler = nullptr; }
    if (g_context) { llama_batch_free(g_batch); llama_free(g_context); g_context = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    g_n_past = 0;
    LOGi("Model freed");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_cer_LlamaService_stringFromJNI(JNIEnv* env, jobject) {
    return env->NewStringUTF("Hello from llama.cpp!");
}
