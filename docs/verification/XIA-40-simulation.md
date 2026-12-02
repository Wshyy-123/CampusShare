# XIA-40 课表数据交换模拟调用

- 执行时间：2026-11-30 16:57:08
- 服务地址：http://localhost:8080
- Java：unknown
- MySQL：C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe  Ver 8.4.9 for Win64 on x86_64 (MySQL Community Server - GPL)
- 代码提交：3dca918

## 调用明细

### 1-合法提交

- 请求：POST http://localhost:8080/api/v1/integration/schedules
- 请求头：{"X-API-Key":"demo-integration-key"}
- 请求体：
```json
{
    "batchId":  "demo-20261130-165706-ok",
    "source":  "教务系统模拟",
    "courses":  [
                    {
                        "startTime":  "18:57",
                        "unitLabel":  "CLS-A101",
                        "location":  "一号教学楼·东区",
                        "className":  "计科2401",
                        "teacher":  "王老师",
                        "endTime":  "20:37",
                        "courseName":  "高等数学",
                        "date":  "2026-12-01"
                    }
                ]
}
```
- 响应状态：200（耗时 72 ms）
- 响应体：
```json
{
    "code":  "OK",
    "message":  "OK",
    "data":  {
                 "batchId":  "demo-20261130-165706-ok",
                 "acceptedCount":  1,
                 "duplicate":  false,
                 "scheduleIds":  [
                                     "17"
                                 ],
                 "message":  "课表写入成功"
             },
    "requestId":  "12946db7-b588-4aa4-b084-4b2d1c1193cb"
}
```

### 2-缺失API-Key

- 请求：POST http://localhost:8080/api/v1/integration/schedules
- 请求头：{}
- 请求体：
```json
{
    "batchId":  "demo-20261130-165706-ok",
    "source":  "教务系统模拟",
    "courses":  [
                    {
                        "startTime":  "18:57",
                        "unitLabel":  "CLS-A101",
                        "location":  "一号教学楼·东区",
                        "className":  "计科2401",
                        "teacher":  "王老师",
                        "endTime":  "20:37",
                        "courseName":  "高等数学",
                        "date":  "2026-12-01"
                    }
                ]
}
```
- 响应状态：401（耗时 23 ms）
- 响应体：
```json
{
    "code":  "INVALID_API_KEY",
    "message":  "API Key 缺失或错误",
    "data":  null,
    "requestId":  "9a525ec3-218e-4d70-a1e2-0bd32d898508"
}
```

### 3-字段错误(缺少教室编号)

- 请求：POST http://localhost:8080/api/v1/integration/schedules
- 请求头：{"X-API-Key":"demo-integration-key"}
- 请求体：
```json
{
    "batchId":  "demo-20261130-165706-bad",
    "courses":  [
                    {
                        "date":  "2026-12-01",
                        "endTime":  "10:00",
                        "teacher":  "李老师",
                        "courseName":  "大学物理",
                        "startTime":  "09:00"
                    }
                ]
}
```
- 响应状态：400（耗时 4 ms）
- 响应体：
```json
{
    "code":  "INVALID_ARGUMENT",
    "message":  "courses[0].unitLabel 教室编号必填",
    "data":  null,
    "requestId":  "9875f861-57fe-4f1b-a191-73e54e658180"
}
```

### 4-重复提交(同一batchId)

- 请求：POST http://localhost:8080/api/v1/integration/schedules
- 请求头：{"X-API-Key":"demo-integration-key"}
- 请求体：
```json
{
    "batchId":  "demo-20261130-165706-ok",
    "source":  "教务系统模拟",
    "courses":  [
                    {
                        "startTime":  "18:57",
                        "unitLabel":  "CLS-A101",
                        "location":  "一号教学楼·东区",
                        "className":  "计科2401",
                        "teacher":  "王老师",
                        "endTime":  "20:37",
                        "courseName":  "高等数学",
                        "date":  "2026-12-01"
                    }
                ]
}
```
- 响应状态：200（耗时 11 ms）
- 响应体：
```json
{
    "code":  "OK",
    "message":  "OK",
    "data":  {
                 "batchId":  "demo-20261130-165706-ok",
                 "acceptedCount":  1,
                 "duplicate":  true,
                 "scheduleIds":  [

                                 ],
                 "message":  "批次已处理，本次未重复写入"
             },
    "requestId":  "c0db954f-6d03-41c7-a3d4-2faa07f9c357"
}
```

> 原始记录见 docs/verification/XIA-40-simulation.json。
