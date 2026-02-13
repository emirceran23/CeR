# Configuration
$MODEL_URL = "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf?download=true"
$MODEL_FILE = "Llama-3.2-3B-Instruct-Q4_K_M.gguf"
$DEST_PATH = "/data/local/tmp/$MODEL_FILE"

# 1. Download Model
Write-Host "Downloading $MODEL_FILE..."
if (!(Test-Path $MODEL_FILE)) {
    Invoke-WebRequest -Uri $MODEL_URL -OutFile $MODEL_FILE
    Write-Host "Download complete."
}
else {
    Write-Host "File already exists. Skipping download."
}

# 2. Push to Device
Write-Host "Pushing to device ($DEST_PATH)..."
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" push $MODEL_FILE $DEST_PATH

Write-Host "Done! You can now run the app."
