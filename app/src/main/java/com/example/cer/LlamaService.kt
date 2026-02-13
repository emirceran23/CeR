package com.example.cer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LlamaService {

    companion object {
        init {
            System.loadLibrary("cer")
        }
    }

    private external fun loadModel(modelPath: String): Int
    private external fun freeModel()
    private external fun generate(prompt: String): String
    private external fun resetContext()

    suspend fun loadModelFile(path: String): Boolean {
        return withContext(Dispatchers.IO) {
            val result = loadModel(path)
            result == 0
        }
    }

    suspend fun generateResponse(prompt: String): String {
        return withContext(Dispatchers.IO) {
            generate(prompt)
        }
    }

    fun clear() {
        freeModel()
    }

    fun reset() {
        resetContext()
    }
}
