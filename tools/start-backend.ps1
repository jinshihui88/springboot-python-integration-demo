# 启动 Spring Boot 后端
# 用法：在项目根目录执行  powershell -ExecutionPolicy Bypass -File tools/start-backend.ps1
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$backendDir = Join-Path (Split-Path -Parent $PSScriptRoot) 'backend'
Push-Location $backendDir
try {
    mvn spring-boot:run
} finally {
    Pop-Location
}
