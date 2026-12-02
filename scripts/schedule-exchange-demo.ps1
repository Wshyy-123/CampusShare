<#
XIA-40 课表数据交换模拟调用。
前置：后端已在 http://localhost:8080 运行，且已执行 011/012 迁移。
输出：docs/verification/XIA-40-simulation.md 与 .json
#>
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$ApiKey = $env:CAMPUSSHARE_INTEGRATION_API_KEY
)

$ErrorActionPreference = "Stop"
if ([string]::IsNullOrWhiteSpace($ApiKey)) { throw "请通过ApiKey参数或CAMPUSSHARE_INTEGRATION_API_KEY配置与后端一致的密钥" }
$repoRoot = Split-Path -Parent $PSScriptRoot
$outDir = Join-Path $repoRoot "docs\verification"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$date = (Get-Date).AddDays(1).ToString("yyyy-MM-dd")
$startTime = (Get-Date).AddHours(2).ToString("HH:mm")
$endTime = (Get-Date).AddHours(3).AddMinutes(40).ToString("HH:mm")
$results = @()

function Invoke-Exchange {
    param([string]$Name, [string]$Body, [hashtable]$Headers)
    $uri = "$BaseUrl/api/v1/integration/schedules"
    $started = Get-Date
    try {
        $response = Invoke-WebRequest -Uri $uri -Method Post -Body $Body `
            -ContentType "application/json; charset=utf-8" -Headers $Headers -UseBasicParsing
        $status = [int]$response.StatusCode
        $content = [System.Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
    } catch {
        if ($_.Exception.Response) {
            $status = [int]$_.Exception.Response.StatusCode
            $stream = $_.Exception.Response.GetResponseStream()
            $memory = New-Object System.IO.MemoryStream
            $stream.CopyTo($memory)
            $content = [System.Text.Encoding]::UTF8.GetString($memory.ToArray())
            $memory.Close(); $stream.Close()
        } else {
            $status = -1
            $content = $_.Exception.Message
        }
    }
    $elapsed = [int]((Get-Date) - $started).TotalMilliseconds
    $script:results += [pscustomobject]@{
        name = $Name
        request = @{ method = "POST"; url = $uri; headers = $Headers; body = ($Body | ConvertFrom-Json) }
        response = @{ status = $status; body = ($content | ConvertFrom-Json); elapsedMs = $elapsed; at = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss") }
    }
}

$validBatch = "demo-$stamp-ok"
$validBody = @{
    batchId = $validBatch
    source = "教务系统模拟"
    courses = @(@{
        unitLabel = "CLS-A101"; location = "一号教学楼·东区"; date = $date
        startTime = $startTime; endTime = $endTime
        courseName = "高等数学"; teacher = "王老师"; className = "计科2401"
    })
} | ConvertTo-Json -Depth 8

Invoke-Exchange -Name "1-合法提交" -Body $validBody -Headers @{ "X-API-Key" = $ApiKey }
Invoke-Exchange -Name "2-缺失API-Key" -Body $validBody -Headers @{}
Invoke-Exchange -Name "3-字段错误(缺少教室编号)" -Body (@{
    batchId = "demo-$stamp-bad"
    courses = @(@{ date = $date; startTime = "09:00"; endTime = "10:00"; courseName = "大学物理"; teacher = "李老师" })
} | ConvertTo-Json -Depth 8) -Headers @{ "X-API-Key" = $ApiKey }
Invoke-Exchange -Name "4-重复提交(同一batchId)" -Body $validBody -Headers @{ "X-API-Key" = $ApiKey }

$commit = "unknown"
try { $commit = (& git -C $repoRoot rev-parse --short HEAD) } catch { }
$java = "unknown"
try { $java = (& java -version 2>&1 | Select-Object -First 1) } catch { }
$mysql = "unknown"
try { $mysql = (& "C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe" --version) } catch { }

$report = @{
    title = "XIA-40 课表数据交换模拟调用"
    executedAt = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss")
    environment = @{
        baseUrl = $BaseUrl; java = "$java"; mysql = "$mysql"; gitCommit = "$commit"
        os = [System.Environment]::OSVersion.VersionString
    }
    results = $results
}
$jsonPath = Join-Path $outDir "XIA-40-simulation.json"
$report | ConvertTo-Json -Depth 10 | Set-Content -Path $jsonPath -Encoding UTF8

$lines = @()
$lines += "# XIA-40 课表数据交换模拟调用"
$lines += ""
$lines += "- 执行时间：$($report.executedAt)"
$lines += "- 服务地址：$BaseUrl"
$lines += "- Java：$java"
$lines += "- MySQL：$mysql"
$lines += "- 代码提交：$commit"
$lines += ""
$lines += "## 调用明细"
$lines += ""
foreach ($item in $results) {
    $lines += "### $($item.name)"
    $lines += ""
    $lines += "- 请求：POST $($item.request.url)"
    $lines += "- 请求头：$($item.request.headers | ConvertTo-Json -Compress)"
    $lines += "- 请求体："
    $lines += '```json'
    $lines += ($item.request.body | ConvertTo-Json -Depth 8)
    $lines += '```'
    $lines += "- 响应状态：$($item.response.status)（耗时 $($item.response.elapsedMs) ms）"
    $lines += "- 响应体："
    $lines += '```json'
    $lines += ($item.response.body | ConvertTo-Json -Depth 8)
    $lines += '```'
    $lines += ""
}
$lines += "> 原始记录见 docs/verification/XIA-40-simulation.json。"
$mdPath = Join-Path $outDir "XIA-40-simulation.md"
$lines | Set-Content -Path $mdPath -Encoding UTF8

Write-Output "Wrote $mdPath"
Write-Output "Wrote $jsonPath"
