# MySQL 5.7.26 数据库入口

当前统一版本：**MySQL 5.7.26、InnoDB、utf8mb4**。不再要求安装8.4。主工程和CI均按5.7.26验证。

## 教室预约审批

新建空库先导入 `001_schema.sql` 和干净演示数据 `002_demo_data.sql`，或改用历史快照；随后依次执行 `010_schedule_import_conflicts.sql`、[015_favorites_credit.sql](015_favorites_credit.sql)、[016_library_spaces.sql](016_library_spaces.sql)、[017_classroom_approval.sql](017_classroom_approval.sql) 和 [018_classroom_application_reason.sql](018_classroom_application_reason.sql)。015 先创建信用申诉表，016 再创建多元空间申请与参与人表，017、018 最后依序扩展预约审批字段。

升级已有库时，先确认已完成 016，再依次执行 017 和 018。017 增加管理员驳回理由列，018 增加申请人提交的教室申请理由列，两者相互独立。原教室预约维持其已有状态，新建教室预约才会进入待审批。确认对应列尚未应用后，每个迁移在同一库只执行一次。

## 图书馆多元空间（2026-12-17）

完成 015 后执行 [016_library_spaces.sql](016_library_spaces.sql)，再启动新版后端。补充多元空间、审核和参与人签到表，以及 30 天示例开放时段。

## 个人中心增量迁移（2026-12-16）

本版新增收藏和信用申诉。新库完成下方初始化及原有增量迁移后、升级库启动新版后端前，都需执行 [015_favorites_credit.sql](015_favorites_credit.sql)。仅新增两张表，可重复运行。013、014 仍为可选场地样例。仅在同一个服务和数据库下同步收藏。

## 选择导入模式

| 目的 | 按顺序导入 | 结果 |
|---|---|---|
| 日常开发、老师现场演示（默认） | `001_schema.sql` → `002_demo_data.sql` → `010_schedule_import_conflicts.sql` → `015_favorites_credit.sql` → `016_library_spaces.sql` → `017_classroom_approval.sql` → `018_classroom_application_reason.sql` | 4个虚构账号、14个基础资源（含7间教室）、一周基础开放及101段占用，预约从空开始 |
| 完整复现2026-11-17本机数据 | `001_schema.sql` → `snapshot_2026-11-17.sql` → `010_schedule_import_conflicts.sql` → `015_favorites_credit.sql` → `016_library_spaces.sql` → `017_classroom_approval.sql` → `018_classroom_application_reason.sql` | 15个基础资源、19条基础预约及审计/违规历史，原日期、旧重复记录均原样保留 |
| 手工测试教室审批 | 先导入日常开发数据，再导入 `demo_classroom_approval_test_data.sql` | 增加3条虚构教室预约，分别为待审批、已驳回和已通过，可核对申请理由及驳回理由 |

两种模式分别导入**新建空库**，不能把两份数据文件叠加。脚本没有DROP/TRUNCATE/DELETE，不负责覆盖旧库。已有数据的开发库只追加缺少的迁移。已应用001—008的库补009课表导入、010课表冲突、011资源元数据和012交换批次。已应用009、011、012的库只补`010_schedule_import_conflicts.sql`。

完整快照只含原项目4个虚构演示账号，未包含本机MySQL账户、连接密码、Session或其他数据库。快照保留绝对日期和全部当前预约历史，包括用于验证的历史记录；它不是每天自动更新的演示数据。旧座位样例的日期和NO_SHOW状态也保留作历史，不代表当前仍能提前预约。旧重复资源#1/#503只保留在快照里，干净初始化版仅保留#1，没有改动本机原库。快照中的 `resource` 和 `resource_block` 使用显式列清单，以兼容011新增的资源元数据和009新增的课表来源列。

## 从空库导入

先在phpStudy的MySQL命令行进入仓库根目录，使用你自己的数据库账号密码连接；数据库名应为空的新库。下面演示默认应用库名：

```sql
CREATE DATABASE campusshare CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE campusshare;
SOURCE campus-share-backend/docs/datebase/mysql57/001_schema.sql;
SOURCE campus-share-backend/docs/datebase/mysql57/002_demo_data.sql;
```

若`campusshare`已经存在，先停在这里，按已有库升级路径处理；不要把这些命令用于覆盖自己的数据。需要快照模式时，最后一行替换为：

```sql
SOURCE campus-share-backend/docs/datebase/mysql57/snapshot_2026-11-17.sql;
```

恢复干净数据或完整快照后，再追加010。脚本默认选择 `campusshare`。自定义库名时，用临时副本把 `USE` 改为该库名，或用 `scripts/mysql57/prepare_legacy.py --database <库名> --output <临时目录>` 生成副本。

```sql
SOURCE campus-share-backend/docs/datebase/010_schedule_import_conflicts.sql;
SOURCE campus-share-backend/docs/datebase/mysql57/015_favorites_credit.sql;
SOURCE campus-share-backend/docs/datebase/mysql57/016_library_spaces.sql;
SOURCE campus-share-backend/docs/datebase/mysql57/017_classroom_approval.sql;
SOURCE campus-share-backend/docs/datebase/mysql57/018_classroom_application_reason.sql;
```

完成日常开发数据导入后，可选导入教室审批手工测试数据：

```sql
SOURCE campus-share-backend/docs/datebase/mysql57/demo_classroom_approval_test_data.sql;
```

该文件仅用于刚按日常开发流程初始化的新测试库。它为 student01、student02 和 teacher01 创建次日 A101、A102、A201 的示例预约，分别处于待审批、已驳回和已通过状态。记录中的申请理由与管理员驳回理由为虚构测试文本。已有或正在使用的数据库不要导入此文件。

导入后核对：

```sql
SELECT VERSION();
SHOW TABLES;
SELECT resource_type, COUNT(*) FROM resource GROUP BY resource_type;
SELECT COUNT(*) FROM resource_catalog_guard WHERE id=1;
```

完成 015 至 018 后共15张表，全部InnoDB；guard行数应为1。基础导出行数及文件校验值在`manifest.json`。

## 图书馆阅览区域示例（可选）

需要演示五种阅览区域时，在已初始化的项目示例库中执行 `mysql57/013_library_reading_areas.sql`。脚本不切换数据库，请先确认当前选中的库。它为一楼 A 区补充综合阅览区，将 011 中原有的二楼 C 系列示例分别标为人文社科、自然科学、报刊和电子阅览区。没有 C 系列示例的干净库会补入缺少的四个座位。该脚本无需重复执行，不修改预约或开放时间。只复现历史快照时跳过此步骤。

在示例库继续执行同目录的 `014_library_map_demo.sql`，可以为以上五区补充编号座位，并仅为本次新增座位写入从执行当天起七天的模拟开放时间（07:30–22:30）。已有座位按编号跳过，不覆盖管理员维护的开放、停用和预约。之后可在“时段管理”维护开放时间。桌位布局为示意，座位状态来自共享可用性接口。013 和 014 均为可选演示数据，不属于表结构迁移。

## 启动与协作

- 后端仍使用`campus-share-backend/`，在IDEA环境变量配置`CAMPUSSHARE_DB_URL`、`CAMPUSSHARE_DB_USERNAME`、`CAMPUSSHARE_DB_PASSWORD`，不提交本机密码。默认数据库名campusshare、端口3306、业务时区Asia/Shanghai。
- 前端在`frontend/`执行`npm ci`，复制`.env.example`为`.env.local`并设`VITE_DATA_MODE=api`，再执行`npm run dev`。本地配置由Git忽略。
- 虚构演示账号：student01、student02、teacher01、admin01；演示密码均为`Campus@123`，不能把它当真实学校账号。
- 所有资源仅能新建当天尚未开始的预约；管理员仍可维护未来课表。干净初始化版课表按导入当天生成七天，示例课程不代表学校真实课表。讨论室可在开始前取消，座位到馆期限仍按成功后30分钟计算。
- 同学开发先读[本次统一开发基准](../../../../docs/校享CampusShare_统一开发基准与MySQL57同步_2026-11-17.md)，继续在主工程分支中扩展。

## 兼容历史迁移与自动验证

历史001—008不重写。新装采用本目录包含009、011、012的基线结构和数据，再追加010。需要验证历史升级路径时，`scripts/mysql57/prepare_legacy.py`只生成临时兼容副本，替换5.7不支持的排序规则并设置InnoDB和时区，不修改原文件。

`scripts/mysql57/verify_exports.py`在三个新建隔离库分别验证干净导入、完整快照和001至012迁移，随后按序应用015至018，检查表结构一致、全部InnoDB、外键完整、申请理由与驳回理由字段独立、数据数量与资源身份唯一性。它拒绝复用已有库，只清理自己创建的隔离库。MySQL客户端密码通过`MYSQL_PWD`或本机配置提供，脚本中没有连接密码。
