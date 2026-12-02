<#
第二次迭代 XIA-15/40/48 接口用例执行与证据采集。
前置：后端 8080 运行，已执行 011/012，演示账号可用。
输出：docs/verification/sprint2/api-evidence.md 与 .json
#>
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$IntegrationKey = $env:CAMPUSSHARE_INTEGRATION_API_KEY,
    [string]$MySqlCommand = "mysql"
)

$ErrorActionPreference = "Stop"
if ([string]::IsNullOrWhiteSpace($IntegrationKey)) { throw "请通过IntegrationKey参数或CAMPUSSHARE_INTEGRATION_API_KEY配置与后端一致的密钥" }
$repoRoot = Split-Path -Parent $PSScriptRoot
$outDir = Join-Path $repoRoot "docs\verification\sprint2"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$mysql = $MySqlCommand
$checks = @()
$today = (Get-Date).ToString("yyyy-MM-dd")
$zone = "+08:00"

function DbCount([string]$sql) {
    $value = & $mysql --host=127.0.0.1 --user=root -N -e $sql 2>$null
    if ($null -eq $value) { return -1 }
    return [int]($value | Select-Object -First 1)
}

function New-ApiSession([string]$account, [string]$password) {
    $session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $csrfResponse = Invoke-WebRequest "$BaseUrl/api/v1/auth/csrf" -WebSession $session -UseBasicParsing
    $csrfJson = [Text.Encoding]::UTF8.GetString($csrfResponse.RawContentStream.ToArray()) | ConvertFrom-Json
    $token = $csrfJson.data.token
    $login = Invoke-WebRequest "$BaseUrl/api/v1/auth/login" -Method Post -WebSession $session `
        -Headers @{ "X-XSRF-TOKEN" = $token } -ContentType "application/json; charset=utf-8" `
        -Body (@{ account = $account; password = $password } | ConvertTo-Json) -UseBasicParsing
    $loginJson = [Text.Encoding]::UTF8.GetString($login.RawContentStream.ToArray()) | ConvertFrom-Json
    $csrfAfter = Invoke-WebRequest "$BaseUrl/api/v1/auth/csrf" -WebSession $session -UseBasicParsing
    $token = ([Text.Encoding]::UTF8.GetString($csrfAfter.RawContentStream.ToArray()) | ConvertFrom-Json).data.token
    return [pscustomobject]@{ Session = $session; Token = $token; User = $loginJson.data }
}

function Invoke-Api {
    param(
        [Microsoft.PowerShell.Commands.WebRequestSession]$Session,
        [string]$Token,
        [string]$Method,
        [string]$Path,
        $Body,
        [hashtable]$Headers = @{}
    )
    $uri = "$BaseUrl$Path"
    $params = @{ Uri = $uri; Method = $Method; UseBasicParsing = $true; TimeoutSec = 15 }
    if ($Session) { $params.WebSession = $Session }
    if ($Token) { $Headers["X-XSRF-TOKEN"] = $Token }
    if ($Headers.Count -gt 0) { $params.Headers = $Headers }
    if ($null -ne $Body) {
        $params.ContentType = "application/json; charset=utf-8"
        $params.Body = ($Body | ConvertTo-Json -Depth 10)
    }
    $started = Get-Date
    try {
        $response = Invoke-WebRequest @params
        $status = [int]$response.StatusCode
        $text = [Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
    } catch {
        $status = [int]$_.Exception.Response.StatusCode
        $stream = $_.Exception.Response.GetResponseStream()
        $memory = New-Object System.IO.MemoryStream
        $stream.CopyTo($memory)
        $text = [Text.Encoding]::UTF8.GetString($memory.ToArray())
        $memory.Close(); $stream.Close()
    }
    return [pscustomobject]@{
        status = $status; body = ($text | ConvertFrom-Json); raw = $text
        elapsedMs = [int]((Get-Date) - $started).TotalMilliseconds
        request = @{ method = $Method; url = $uri; body = $Body }
    }
}

function Add-Check([string]$caseId, [string]$title, [bool]$pass, [string]$expected, $actual) {
    $script:checks += [pscustomobject]@{
        caseId = $caseId; title = $title; result = if ($pass) { "通过" } else { "失败" }
        expected = $expected; actual = $actual
    }
}

$admin = New-ApiSession "admin01" "Campus@123"
$student = New-ApiSession "stu2024001" "Campus@123"
$teacher = New-ApiSession "tea2024001" "Campus@123"

& $mysql --host=127.0.0.1 --user=root -e @"
USE campusshare;
DELETE FROM violation_record WHERE reservation_id IN (SELECT id FROM reservation WHERE client_request_id LIKE 't48-%');
DELETE FROM reservation_event WHERE reservation_id IN (SELECT id FROM reservation WHERE client_request_id LIKE 't48-%');
DELETE FROM reservation WHERE client_request_id LIKE 't48-%';
DELETE FROM resource_block WHERE reason LIKE '接口%' OR reason LIKE '幂等课程%' OR reason LIKE '页面录入冲突课程%';
DELETE FROM schedule_exchange_batch WHERE batch_id LIKE 't40-%';
"@ 2>$null | Out-Null

$resources = Invoke-Api $student.Session $student.Token "GET" "/api/v1/resources" $null
$resourceList = @($resources.body.data)
function Find-Resource([string]$unit) {
    return $resourceList | Where-Object { $_.unitLabel -eq $unit } | Select-Object -First 1
}
$room101 = Find-Resource "A-01"
$clsB101 = Find-Resource "CLS-B101"
$clsA201 = Find-Resource "CLS-A201"
$clsA1001 = Find-Resource "CLS-A1001"

$baseStart = (Get-Date).AddHours(1).AddMinutes(5)
$baseStart = [datetime]::new($baseStart.Year, $baseStart.Month, $baseStart.Day, $baseStart.Hour, $baseStart.Minute, 0)
$start1 = $baseStart; $end1 = $start1.AddHours(1)
$start2 = $start1.AddHours(1); $end2 = $start2.AddHours(1)
$start3 = $start2.AddHours(1); $end3 = $start3.AddHours(1)
$iso = { param($d) $d.ToString("yyyy-MM-dd'T'HH:mm:ss") + $zone }
$stamp = Get-Date -Format "HHmmss"

# TC-XIA48-02
$before = DbCount "SELECT COUNT(*) FROM campusshare.reservation"
$adminCreate = Invoke-Api $admin.Session $admin.Token "POST" "/api/v1/reservations" @{
    resourceId = $room101.resourceId; startTime = (& $iso $start2); endTime = (& $iso $end2)
    clientRequestId = "t48-admin-$stamp"
}
$after = DbCount "SELECT COUNT(*) FROM campusshare.reservation"
Add-Check "TC-XIA48-02" "管理员会话直接调用创建预约接口被拒绝" `
    ($adminCreate.status -eq 403 -and $adminCreate.body.code -eq "FORBIDDEN" -and $before -eq $after) `
    "403 FORBIDDEN 且预约数不变" `
    @{ status = $adminCreate.status; code = $adminCreate.body.code; message = $adminCreate.body.message; before = $before; after = $after }

# TC-XIA48-03
$studentMineBefore = Invoke-Api $student.Session $student.Token "GET" "/api/v1/reservations/mine" $null
$adminProxy = Invoke-Api $admin.Session $admin.Token "POST" "/api/v1/reservations" @{
    resourceId = $room101.resourceId; startTime = (& $iso $start2); endTime = (& $iso $end2)
    clientRequestId = "t48-proxy-$stamp"
} @{ "X-Requested-For-User" = "stu2024001" }
$studentMineAfter = Invoke-Api $student.Session $student.Token "GET" "/api/v1/reservations/mine" $null
$beforeCount = @($studentMineBefore.body.data.items).Count
$afterCount = @($studentMineAfter.body.data.items).Count
Add-Check "TC-XIA48-03" "管理员代他人创建预约被拒绝" `
    ($adminProxy.status -eq 403 -and $adminProxy.body.code -eq "FORBIDDEN" -and $beforeCount -eq $afterCount) `
    "403 FORBIDDEN 且学生预约数不变" `
    @{ status = $adminProxy.status; code = $adminProxy.body.code; studentBefore = $beforeCount; studentAfter = $afterCount }

# TC-XIA48-04
$studentCreate = Invoke-Api $student.Session $student.Token "POST" "/api/v1/reservations" @{
    resourceId = $room101.resourceId; startTime = (& $iso $start1); endTime = (& $iso $end1)
    clientRequestId = "t48-student-$stamp"
}
$studentMine = Invoke-Api $student.Session $student.Token "GET" "/api/v1/reservations/mine" $null
$mineItems = @($studentMine.body.data.items)
$studentFound = $mineItems | Where-Object { $_.reservationId -eq $studentCreate.body.data.reservationId }
Add-Check "TC-XIA48-04" "学生当天预约成功" `
    ($studentCreate.status -eq 201 -and $null -ne $studentFound) `
    "201 且出现在我的预约" `
    @{ status = $studentCreate.status; reservationId = $studentCreate.body.data.reservationId; mineCount = $mineItems.Count }

# TC-XIA48-05
$teacherCreate = Invoke-Api $teacher.Session $teacher.Token "POST" "/api/v1/reservations" @{
    resourceId = $room101.resourceId; startTime = (& $iso $start3); endTime = (& $iso $end3)
    clientRequestId = "t48-teacher-$stamp"
}
$teacherMine = Invoke-Api $teacher.Session $teacher.Token "GET" "/api/v1/reservations/mine" $null
$teacherItems = @($teacherMine.body.data.items)
$teacherFound = $teacherItems | Where-Object { $_.reservationId -eq $teacherCreate.body.data.reservationId }
Add-Check "TC-XIA48-05" "教师当天预约成功" `
    ($teacherCreate.status -eq 201 -and $null -ne $teacherFound) `
    "201 且出现在我的预约" `
    @{ status = $teacherCreate.status; reservationId = $teacherCreate.body.data.reservationId; mineCount = $teacherItems.Count }

# TC-XIA48-07
$adminQuery = Invoke-Api $admin.Session $admin.Token "GET" "/api/v1/admin/reservations?location=%E5%9B%BE%E4%B9%A6%E9%A6%86&date=$today&page=1&size=20" $null
$adminTotal = $adminQuery.body.data.total
Add-Check "TC-XIA48-07" "管理员可查询历史预约" `
    ($adminQuery.status -eq 200 -and $adminTotal -ge 1) `
    "200 且地点=图书馆的记录数>=1" `
    @{ status = $adminQuery.status; total = $adminTotal; first = @($adminQuery.body.data.items)[0] }

# TC-XIA40-02
$blockBefore = DbCount "SELECT COUNT(*) FROM campusshare.resource_block WHERE block_type='TEACHING'"
$validBody = @{
    batchId = "t40-valid-$stamp"; source = "接口测试"
    courses = @(@{
        unitLabel = $clsB101.unitLabel; location = $clsB101.location; date = $today
        startTime = $start1.ToString("HH:mm"); endTime = $end1.ToString("HH:mm")
        courseName = "接口测试课程"; teacher = "接口老师"; className = "测试班"
    })
}
$integration = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" $validBody @{ "X-API-Key" = $IntegrationKey }
$blockAfter = DbCount "SELECT COUNT(*) FROM campusshare.resource_block WHERE block_type='TEACHING'"
Add-Check "TC-XIA40-02" "合法课表提交成功并写入" `
    ($integration.status -eq 200 -and $integration.body.data.acceptedCount -eq 1 -and $blockAfter -eq $blockBefore + 1) `
    "200、acceptedCount=1、教学占用+1" `
    @{ status = $integration.status; data = $integration.body.data; blockBefore = $blockBefore; blockAfter = $blockAfter }

# TC-XIA40-03
$noKey = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" $validBody
$wrongKey = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" $validBody @{ "X-API-Key" = "wrong-key" }
$expiredKey = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" $validBody @{ "X-API-Key" = "expired-key" }
$blockAfterAuth = DbCount "SELECT COUNT(*) FROM campusshare.resource_block WHERE block_type='TEACHING'"
Add-Check "TC-XIA40-03" "身份校验失败被拒绝且不写入" `
    ($noKey.status -eq 401 -and $wrongKey.status -eq 401 -and $expiredKey.status -eq 401 -and $blockAfterAuth -eq $blockAfter) `
    "三次均 401，课程数不变" `
    @{ noKey = $noKey.status; wrongKey = $wrongKey.status; expiredKey = $expiredKey.status; blocks = $blockAfterAuth }

# TC-XIA40-04
$badUnit = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" @{
    batchId = "t40-badunit-$stamp"
    courses = @(@{ date = $today; startTime = "09:00"; endTime = "10:00"; courseName = "课程"; teacher = "老师" })
} @{ "X-API-Key" = $IntegrationKey }
$badTime = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" @{
    batchId = "t40-badtime-$stamp"
    courses = @(@{ unitLabel = $clsB101.unitLabel; date = $today; startTime = "9:99"; endTime = "10:00"; courseName = "课程"; teacher = "老师" })
} @{ "X-API-Key" = $IntegrationKey }
$badRange = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" @{
    batchId = "t40-badrange-$stamp"
    courses = @(@{ unitLabel = $clsB101.unitLabel; date = $today; startTime = "11:00"; endTime = "10:00"; courseName = "课程"; teacher = "老师" })
} @{ "X-API-Key" = $IntegrationKey }
$blockAfterBad = DbCount "SELECT COUNT(*) FROM campusshare.resource_block WHERE block_type='TEACHING'"
Add-Check "TC-XIA40-04" "数据错误返回字段级错误" `
    ($badUnit.status -eq 400 -and $badUnit.body.message -match "unitLabel" -and
     $badTime.status -eq 400 -and $badTime.body.message -match "startTime" -and
     $badRange.status -eq 400 -and $badRange.body.message -match "时间区间" -and
     $blockAfterBad -eq $blockAfterAuth) `
    "400 且提示字段名，课程数不变" `
    @{ noUnit = $badUnit.body.message; badTime = $badTime.body.message; badRange = $badRange.body.message; blocks = $blockAfterBad }

# TC-XIA40-05
$idemBody = @{
    batchId = "t40-idem-$stamp"
    courses = @(@{
        unitLabel = $clsA201.unitLabel; location = $clsA201.location; date = $today
        startTime = $start2.ToString("HH:mm"); endTime = $end2.ToString("HH:mm")
        courseName = "幂等课程"; teacher = "幂等老师"
    })
}
$first = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" $idemBody @{ "X-API-Key" = $IntegrationKey }
$second = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" $idemBody @{ "X-API-Key" = $IntegrationKey }
$blockAfterIdem = DbCount "SELECT COUNT(*) FROM campusshare.resource_block WHERE block_type='TEACHING'"
$newBatchBody = @{
    batchId = "t40-idem-new-$stamp"
    courses = $idemBody.courses
}
$third = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" $newBatchBody @{ "X-API-Key" = $IntegrationKey }
Add-Check "TC-XIA40-05" "重复提交按幂等键不重复写入" `
    ($first.status -eq 200 -and $second.status -eq 200 -and $second.body.data.duplicate -eq $true -and
     $blockAfterIdem -eq $blockAfterBad + 1 -and $third.status -eq 409) `
    "重复批次 duplicate=true，课程数只+1；新键同内容 409" `
    @{ first = $first.body.data; second = $second.body.data; newBatch = @{ status = $third.status; code = $third.body.code }; blocks = $blockAfterIdem }

# TC-XIA40-06
$pageBlock = Invoke-Api $admin.Session $admin.Token "POST" "/api/v1/admin/resources/$($clsA1001.resourceId)/teaching-blocks" @{
    startTime = (& $iso $start3); endTime = (& $iso $end3); reason = "页面录入冲突课程"
}
$apiConflict = Invoke-Api $null $null "POST" "/api/v1/integration/schedules" @{
    batchId = "t40-conflict-$stamp"
    courses = @(@{
        unitLabel = $clsA1001.unitLabel; location = $clsA1001.location; date = $today
        startTime = $start3.ToString("HH:mm"); endTime = $end3.ToString("HH:mm")
        courseName = "接口冲突课程"; teacher = "接口老师"
    })
} @{ "X-API-Key" = $IntegrationKey }
Add-Check "TC-XIA40-06" "与课表管理共用同一套校验与写入规则" `
    ($pageBlock.status -eq 201 -and $apiConflict.status -eq 409 -and $apiConflict.body.code -eq "SCHEDULE_CONFLICT") `
    "页面录入成功，接口同时间返回 409 SCHEDULE_CONFLICT；两处使用同一冲突校验" `
    @{ pageStatus = $pageBlock.status; pageMessage = $pageBlock.body.message; apiStatus = $apiConflict.status; apiCode = $apiConflict.body.code; apiMessage = $apiConflict.body.message }

$result = @{
    title = "第二次迭代 XIA-15/40/48 接口用例执行"
    executedAt = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss")
    environment = @{ baseUrl = $BaseUrl; today = $today; resources = @($resourceList.Count) }
    checks = $checks
}
$result | ConvertTo-Json -Depth 10 | Set-Content -Path (Join-Path $outDir "api-evidence.json") -Encoding UTF8

$lines = @()
$lines += "# 第二次迭代接口用例执行证据"
$lines += ""
$lines += "- 执行时间：$($result.executedAt)"
$lines += "- 服务地址：$BaseUrl"
$lines += "- 业务日期：$today"
$lines += "- 账号：admin01 / stu2024001 / tea2024001"
$lines += ""
$lines += "| 用例 | 结论 | 预期 | 实际 |"
$lines += "| --- | --- | --- | --- |"
foreach ($item in $checks) {
    $actual = ($item.actual | ConvertTo-Json -Compress -Depth 8)
    $lines += "| $($item.caseId) $($item.title) | $($item.result) | $($item.expected) | $actual |"
}
$lines | Set-Content -Path (Join-Path $outDir "api-evidence.md") -Encoding UTF8

$checks | ForEach-Object { Write-Output ("{0} {1} {2}" -f $_.caseId, $_.result, $_.title) }
