# 第二次迭代接口用例执行证据

- 执行时间：2026-11-30 16:57:01
- 服务地址：http://localhost:8080
- 业务日期：2026-11-30
- 账号：admin01 / stu2024001 / tea2024001

| 用例 | 结论 | 预期 | 实际 |
| --- | --- | --- | --- |
| TC-XIA48-02 管理员会话直接调用创建预约接口被拒绝 | 通过 | 403 FORBIDDEN 且预约数不变 | {"before":3,"status":403,"code":"FORBIDDEN","message":"管理员账号不能创建预约","after":3} |
| TC-XIA48-03 管理员代他人创建预约被拒绝 | 通过 | 403 FORBIDDEN 且学生预约数不变 | {"status":403,"code":"FORBIDDEN","studentBefore":0,"studentAfter":0} |
| TC-XIA48-04 学生当天预约成功 | 通过 | 201 且出现在我的预约 | {"reservationId":"9","status":201,"mineCount":1} |
| TC-XIA48-05 教师当天预约成功 | 通过 | 201 且出现在我的预约 | {"reservationId":"10","status":201,"mineCount":1} |
| TC-XIA48-07 管理员可查询历史预约 | 通过 | 200 且地点=图书馆的记录数>=1 | {"status":200,"first":{"reservationId":"10","resourceId":"20","resourceName":"图书馆A区01座","resourceType":"LIBRARY_SEAT","location":"图书馆一楼","unitLabel":"A-01","userAccount":"tea2024001","userDisplayName":"教师演示账号","startTime":"2026-11-30T20:02:00+08:00","endTime":"2026-11-30T21:02:00+08:00","status":"RESERVED","createdAt":"2026-11-30T16:57:01.095+08:00"},"total":2} |
| TC-XIA40-02 合法课表提交成功并写入 | 通过 | 200、acceptedCount=1、教学占用+1 | {"status":200,"data":{"batchId":"t40-valid-165700","acceptedCount":1,"duplicate":false,"scheduleIds":["14"],"message":"课表写入成功"},"blockAfter":3,"blockBefore":2} |
| TC-XIA40-03 身份校验失败被拒绝且不写入 | 通过 | 三次均 401，课程数不变 | {"blocks":3,"wrongKey":401,"noKey":401,"expiredKey":401} |
| TC-XIA40-04 数据错误返回字段级错误 | 通过 | 400 且提示字段名，课程数不变 | {"noUnit":"courses[0].unitLabel 教室编号必填","badTime":"courses[0].startTime 时间格式必须为 HH:mm","blocks":3,"badRange":"courses[0].endTime 时间区间不合法，必须晚于 startTime"} |
| TC-XIA40-05 重复提交按幂等键不重复写入 | 通过 | 重复批次 duplicate=true，课程数只+1；新键同内容 409 | {"blocks":4,"newBatch":{"code":"SCHEDULE_CONFLICT","status":409},"first":{"batchId":"t40-idem-165700","acceptedCount":1,"duplicate":false,"scheduleIds":["15"],"message":"课表写入成功"},"second":{"batchId":"t40-idem-165700","acceptedCount":1,"duplicate":true,"scheduleIds":[],"message":"批次已处理，本次未重复写入"}} |
| TC-XIA40-06 与课表管理共用同一套校验与写入规则 | 通过 | 页面录入成功，接口同时间返回 409 SCHEDULE_CONFLICT；两处使用同一冲突校验 | {"apiStatus":409,"apiCode":"SCHEDULE_CONFLICT","apiMessage":"该时段与已有教学占用重叠","pageStatus":201,"pageMessage":"教学占用已保存"} |
