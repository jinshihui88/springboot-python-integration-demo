# 启动 Python FastAPI 服务（方式二）
# 用法：在项目根目录执行  powershell -ExecutionPolicy Bypass -File tools/start-python.ps1
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$projectRoot = Split-Path -Parent $PSScriptRoot
$pythonDir = Join-Path $projectRoot 'python'
$venvDir = Join-Path $pythonDir '.venv'
$venvPython = Join-Path $venvDir 'Scripts\python.exe'

if (-not (Test-Path $venvPython)) {
    Write-Host '创建虚拟环境 ...'
    python -m venv $venvDir
}

Write-Host '安装依赖 ...'
& $venvPython -m pip install --disable-pip-version-check -r (Join-Path $pythonDir 'requirements.txt')

$port = if ($env:PYTHON_PORT) { $env:PYTHON_PORT } else { '8000' }
Write-Host "启动 FastAPI: http://127.0.0.1:$port"
Push-Location (Join-Path $pythonDir 'api')
try {
    & $venvPython -m uvicorn app:app --host 127.0.0.1 --port $port
} finally {
    Pop-Location
}
