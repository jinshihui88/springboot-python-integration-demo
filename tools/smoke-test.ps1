# 端到端冒烟测试：验证三种集成方式是否全部可用
# 用法：powershell -ExecutionPolicy Bypass -File tools/smoke-test.ps1
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Add-Type -AssemblyName System.Net.Http

$base = if ($env:BASE_URL) { $env:BASE_URL } else { 'http://127.0.0.1:8080' }
$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(30)

function Invoke-Api {
    param(
        [string]$Method,
        [string]$Path,
        [string]$Body
    )
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::$Method, "$base$Path")
    if ($Body) {
        $request.Content = New-Object System.Net.Http.StringContent($Body, [System.Text.Encoding]::UTF8, 'application/json')
    }
    $response = $client.SendAsync($request).GetAwaiter().GetResult()
    $content = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
    return [pscustomobject]@{ Status = [int]$response.StatusCode; Body = $content }
}

function Show-Case {
    param([string]$Title, $Result)
    Write-Host ''
    Write-Host ("=== " + $Title + " ===")
    Write-Host ("HTTP " + $Result.Status)
    try {
        $json = $Result.Body | ConvertFrom-Json
        Write-Host ($json | ConvertTo-Json -Depth 10)
    } catch {
        Write-Host $Result.Body
    }
}

function Wait-Task {
    param([string]$TaskId, [int]$TimeoutSeconds = 20)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        $result = Invoke-Api -Method 'GET' -Path "/api/tasks/$TaskId"
        $task = $result.Body | ConvertFrom-Json
        if ($task.data.status -in @('SUCCESS', 'FAILED', 'TIMEOUT', 'CANCELLED')) {
            return $result
        }
        Start-Sleep -Milliseconds 300
    }
    return Invoke-Api -Method 'GET' -Path "/api/tasks/$TaskId"
}

Write-Host '########## 0. 环境自检 ##########'
Show-Case 'GET /api/python/health' (Invoke-Api -Method 'GET' -Path '/api/python/health')

Write-Host ''
Write-Host '########## 1. 方式一：ProcessBuilder ##########'
Show-Case 'POST /api/process/calculate (1 + 2)' (Invoke-Api -Method 'POST' -Path '/api/process/calculate' -Body '{"a":1,"b":2,"operation":"add"}')
Show-Case 'POST /api/process/calculate (除数为 0 -> 业务错误)' (Invoke-Api -Method 'POST' -Path '/api/process/calculate' -Body '{"a":1,"b":0,"operation":"divide"}')
Show-Case 'POST /api/process/calculate (非法 operation -> 参数校验)' (Invoke-Api -Method 'POST' -Path '/api/process/calculate' -Body '{"a":1,"b":2,"operation":"pow"}')

Write-Host ''
Write-Host '########## 2. 方式二：HTTP / REST ##########'
Show-Case 'POST /api/http/calculate (3 * 4)' (Invoke-Api -Method 'POST' -Path '/api/http/calculate' -Body '{"a":3,"b":4,"operation":"multiply"}')
Show-Case 'POST /api/http/predict' (Invoke-Api -Method 'POST' -Path '/api/http/predict' -Body '{"features":[1.2,0.5,-0.8,2.0],"delayMs":0}')
Show-Case 'POST /api/http/calculate (除数为 0 -> Python 返回 400)' (Invoke-Api -Method 'POST' -Path '/api/http/calculate' -Body '{"a":1,"b":0,"operation":"divide"}')

Write-Host ''
Write-Host '########## 3. 方式三：异步任务 ##########'
$submit = Invoke-Api -Method 'POST' -Path '/api/tasks' -Body '{"taskType":"ANALYZE","payload":{"values":[10,20,30,40,50]},"businessKey":"smoke-analyze-001"}'
Show-Case 'POST /api/tasks (ANALYZE)' $submit
$taskId = ($submit.Body | ConvertFrom-Json).data.taskId
Show-Case "GET /api/tasks/$taskId (轮询直到结束)" (Wait-Task -TaskId $taskId)

$submitAgain = Invoke-Api -Method 'POST' -Path '/api/tasks' -Body '{"taskType":"ANALYZE","payload":{"values":[10,20,30,40,50]},"businessKey":"smoke-analyze-001"}'
Show-Case 'POST /api/tasks (相同 businessKey -> 幂等)' $submitAgain

$submitPredict = Invoke-Api -Method 'POST' -Path '/api/tasks' -Body '{"taskType":"PREDICT","payload":{"features":[0.8,1.5,-0.3],"delayMs":1500}}'
Show-Case 'POST /api/tasks (PREDICT, 模拟耗时 1.5 秒)' $submitPredict
$predictId = ($submitPredict.Body | ConvertFrom-Json).data.taskId
Show-Case "GET /api/tasks/$predictId (轮询直到结束)" (Wait-Task -TaskId $predictId)

$submitSlow = Invoke-Api -Method 'POST' -Path '/api/tasks' -Body '{"taskType":"PREDICT","payload":{"features":[0.8,1.5,-0.3],"delayMs":10000}}'
$slowId = ($submitSlow.Body | ConvertFrom-Json).data.taskId
Start-Sleep -Milliseconds 500
Show-Case "POST /api/tasks/$slowId/cancel (取消运行中的任务)" (Invoke-Api -Method 'POST' -Path "/api/tasks/$slowId/cancel")

Show-Case 'POST /api/tasks (不支持的任务类型)' (Invoke-Api -Method 'POST' -Path '/api/tasks' -Body '{"taskType":"UNKNOWN","payload":{}}')
Show-Case 'GET /api/tasks?limit=5' (Invoke-Api -Method 'GET' -Path '/api/tasks?limit=5')

$client.Dispose()
Write-Host ''
Write-Host '冒烟测试执行完毕'
