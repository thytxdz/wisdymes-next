# 黄金样板：物料管理

物料管理是所有主数据功能的样板。新建一个主数据功能（客户、供应商、班次、工装……）时，**逐个文件对照物料来写**，不要自由发挥。AI 和工程师都一样。

## 一、文件清单

一个主数据功能由下面这些文件组成（以物料为例）：

| 层 | 文件 | 作用 |
|---|---|---|
| 数据库 | `backend/masterdata/src/main/resources/db/migration/masterdata/V20261030_0005__create_material.sql` | 建表。标准列：主键、业务编码、业务字段、`ext`、`version`、`deleted`、四个审计字段；编码在未删除的数据里唯一 |
| 实体 | `masterdata/material/Material.java` | 继承 `AuditableEntity`；`@Version`、`@TableLogic`；`ext` 用 `JsonbMapTypeHandler`；可以清空的字段加 `updateStrategy = ALWAYS` |
| 数据访问 | `masterdata/material/MaterialMapper.java` | 继承 `BaseMapper` 即可；复杂查询写 XML（参照 `platform` 的 `UserAccountMapper.xml`） |
| 入参出参 | `masterdata/material/MaterialDtos.java` | 记录类型：查看、查询条件、新建、修改（带 `version`）、导入结果。校验注解写在这里，提示文字用 `{翻译键}` |
| 业务规则 | `masterdata/material/MaterialService.java` | 编码重复检查、乐观锁、软删除、按编码导入；每个写操作都写审计日志 |
| 导入导出 | `masterdata/material/MaterialExcel.java` | 列定义、表头翻译、导入先解密再全部校验，有错整批不导入 |
| 接口 | `masterdata/material/MaterialController.java` | 只做参数接收和权限声明；查询条件用 `@ParameterObject` |
| 权限 | `masterdata/material/MaterialPermissions.java` | 声明 `模块.对象.动作` 权限编码 |
| 对外接口 | `masterdata/MaterialCatalog.java`、`MaterialInfo.java` | 放在模块根包，其他模块只能通过它查物料 |
| 后端文案 | `masterdata/src/main/resources/i18n/masterdata/messages.properties`、`messages_en.properties` | 错误提示、Excel 表头、类型名称 |
| 接口测试 | `backend/mes-server/src/test/java/.../masterdata/MaterialApiTests.java` | 见下面"必须测的东西" |
| 前端接口 | `frontend/apps/admin/src/api/material.ts` | 类型全部来自自动生成的 `schema.d.ts`，不手写 |
| 列表页 | `frontend/apps/admin/src/views/masterdata/material/MaterialListView.vue` | 只**声明**查询条件（`SEARCH_FIELDS`）和表格列（`COLUMNS`），查询栏、表格、"设置"弹窗用公共组件；按钮按权限显示 |
| 列表公共组件 | `frontend/apps/admin/src/components/list/` | `SearchBar`、`ListTable`、`ViewSettingsDialog`、`useViewSettings`。每个用户可以自己调整查询条件（显示、顺序、初始值）和表格列（显示、顺序、列宽），保存在数据库里，只对自己生效。**不要在页面里手写查询表单和表格列** |
| 编辑弹窗 | `.../MaterialFormDialog.vue` | 新建和编辑共用；后端返回的字段错误显示在输入框下面 |
| 导入弹窗 | `.../MaterialImportDialog.vue` | 下载模板、上传、逐行显示错误 |
| 页面测试 | `.../MaterialListView.spec.ts` | 数据显示、按用户设置带初始值和隐藏列、按权限隐藏按钮 |
| 前端文案 | `frontend/apps/admin/src/locales/zh-CN.ts`、`en-US.ts` | 页面文字 |
| 路由和菜单 | `frontend/apps/admin/src/router/index.ts`、`layouts/menu.ts` | 加路由（带 `permission`）和菜单项 |

## 二、新建一个主数据功能的步骤

1. **建表**：复制物料的迁移脚本，改表名和业务字段，文件名用当天日期和下一个序号（全仓库唯一）。
2. **后端**：在模块里新建一个子包（例如 `masterdata/customer`），照着物料的 8 个文件写。
3. **对外接口**：只有其他模块确实需要时才加，放在模块根包。
4. **文案**：后端 `messages.properties` 和 `messages_en.properties` 同时加；前端 `zh-CN.ts` 和 `en-US.ts` 同时加。
5. **测试**：照着 `MaterialApiTests` 写。
6. **运行 `bin/gate`**：后端测试会自动更新 `openapi.json`，前端随后重新生成类型并检查。
7. **前端**：在 `api/` 下加接口文件，在 `views/` 下加页面，再加路由和菜单。列表页给一个唯一的页面标识（`模块.对象.list`，例如 `masterdata.customer.list`）传给 `useViewSettings`；查询条件的 `key` 和后端查询参数同名，表格列的 `key` 和后端返回字段同名；默认不显示的列写 `visible: false`。全员的默认样子就是代码里的声明，要调整就改代码。
8. **再运行 `bin/gate`**，全部通过才算完成。

## 三、必须测的东西

每个主数据功能至少覆盖：

- 新建、查询、修改、删除走通，审计日志里有 CREATE、UPDATE、DELETE
- 编码重复时返回 409，中英文提示都对
- 删除后同一个编码可以重新创建
- 两人同时修改时，后保存的人收到"已被他人修改"
- 填写有误时逐个字段返回错误，提示是人能看懂的话
- 只有查看权限的人不能新建（403）
- 导出后再导入能按编码新增或更新；有错误的文件整批不导入并指出行号

## 四、几个容易踩的坑

| 坑 | 正确做法 |
|---|---|
| 用户清空了"规格"再保存，数据库里还是旧值 | MyBatis-Plus 默认跳过空值。可以清空的字段加 `@TableField(updateStrategy = FieldStrategy.ALWAYS)` |
| 计数查询报 GROUP BY 错误 | 查询条件里不要带排序，排序在分页或列表查询时再加 |
| 校验提示显示成英文正则表达式 | 校验注解写 `message = "{翻译键}"`，翻译写进模块的 messages 文件 |
| 用字符串写列名 `apply("lower(name) = ...")` | 禁止。只用 Lambda 写法；需要不区分大小写，就在保存时统一转换 |
| 导入直接读上传的文件 | 先经过 `FileDecryptor` 端口，客户的加密软件加密过的文件才能读 |
| 前端手写接口类型 | 用 `schema.d.ts` 里生成的类型，后端改字段时前端才会编译报错 |
| 页面里直接写中文 | 一律用翻译键，中英文语言包同时加 |
| 接口测试里用 Spring Security 自带的 `csrf()` | 会把整个应用的防伪令牌存储方式换掉，导致真实登录流程的测试随机失败。用 `TestRequests.xsrf()` |
| 列表页自己写查询表单和 `el-table-column` | 用 `components/list` 的公共组件，否则用户的"设置"对这个页面不起作用 |
