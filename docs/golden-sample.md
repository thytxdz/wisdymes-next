# 黄金样板：物料管理

物料管理是所有主数据功能的样板。新建一个主数据功能（客户、供应商、班次、工装……）时，**逐个文件对照物料来写**，不要自由发挥。AI 和工程师都一样。

## 一、文件清单

一个主数据功能由下面这些文件组成（以物料为例）：

| 层 | 文件 | 作用 |
|---|---|---|
| 数据库 | `backend/masterdata/src/main/resources/db/migration/masterdata/V20261030_0005__create_material.sql` | 建表。标准列：主键（新表写 `id bigint primary key default platform.next_id()`，即 TSID；物料表建得早，由后来的迁移改成同样的默认值）、业务编码、业务字段、`ext`、`version`、`deleted`、四个审计字段；编码在未删除的数据里唯一 |
| 实体 | `masterdata/material/Material.java` | 继承 `AuditableEntity`；`@Version`、`@TableLogic`；`ext` 用 `JsonbMapTypeHandler`；可以清空的字段加 `updateStrategy = ALWAYS` |
| 数据访问 | `masterdata/material/MaterialMapper.java` | 继承 `BaseMapper` 即可；复杂查询写 XML（参照 `platform` 的 `UserAccountMapper.xml`） |
| 入参出参 | `masterdata/material/MaterialDtos.java` | 记录类型：查看、查询条件、新建、修改（带 `version`）、导入结果。校验注解写在这里，提示文字用 `{翻译键}` |
| 业务规则 | `masterdata/material/MaterialService.java` | 编码重复检查、乐观锁、软删除、按编码导入；每个写操作都写审计日志 |
| 导入导出 | `masterdata/material/MaterialExcel.java` | 列定义、表头翻译、导入先解密再全部校验，有错整批不导入 |
| 接口 | `masterdata/material/MaterialController.java` | 只做参数接收和权限声明；查询条件用 `@ParameterObject` |
| 权限 | `masterdata/material/MaterialPermissions.java` | 声明 `模块.对象.动作` 权限编码：标准动作查看、新增、编辑、删除、导出、导入，用不到的不声明 |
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
- 数据状态：草稿可以删除和改编码；启用后不能删除（409）、不能改编码；停用后可以重新启用；"保存并启用"直接是启用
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

## 五、树形主数据：组织架构

有上下级关系的主数据（组织架构，以后的设备层级、库位层级等）照着**组织架构**写，它在物料样板的基础上多了下面这些：

| 层 | 文件 | 和物料不同的地方 |
|---|---|---|
| 数据库 | `platform/.../V20261109_0001__create_site_and_org_unit.sql` 里的 `org_unit` | 多 `parent_id`（指向自己）和 `sort_order` |
| 实体 | `platform/org/OrgUnit.java` | `parentId` 加 `updateStrategy = ALWAYS`，否则移到最顶层（清空上级）保存不进去 |
| 业务规则 | `platform/org/OrgUnitService.java` | 上级必须存在；不能移到自己或自己的下级下面；有下级不能删除；改树结构前先 `lockTree()` 排队，防止两个人同时移动造成循环 |
| 接口 | `platform/org/OrgUnitController.java` | 列表一次返回全部（平铺），不分页 |
| 前端接口 | `frontend/.../api/orgUnit.ts` | 生成的类型把 `parentId` 当成必有的数字，这里改正为 `number \| null` |
| 拼树 | `frontend/.../views/platform/org/orgTree.ts` | `buildOrgTree` 拼树并按条件过滤（保留上级），`subtreeIds` 找出不能选作上级的节点 |
| 列表页 | `.../OrgUnitListView.vue` | 仍然用 `components/list`；给 `ListTable` 加 `row-key="id"` 和 `default-expand-all` 就按树显示；查询在浏览器里完成 |
| 编辑弹窗 | `.../OrgUnitFormDialog.vue` | 上级用 `el-tree-select`；编辑时排除自己和下级；"新增下级"会预先选好上级 |
| 测试 | `OrgUnitApiTests.java`、`orgTree.spec.ts`、`OrgUnitListView.spec.ts` | 多测：移动分支、不能形成循环、有下级不能删、已删除的不能当上级 |

只有一条数据的配置（例如**工厂信息** `platform/site`）不是列表，而是一个表单页：没有新建和删除，数据由数据库脚本创建。

## 六、数据状态：草稿 → 启用 → 停用（2026-11-16）

所有主数据（和业务字典的值）都有状态，代替"删除前检查有没有被引用"。照物料写：

| 层 | 做法 |
|---|---|
| 数据库 | `status varchar(16) not null default 'DRAFT'`，加 check 约束；不要再用 `enabled` |
| 实体 | 字段类型 `platform.data.DataStatus` |
| 入参 | 新建带 `Boolean activate`（"保存并启用"）；修改带 `code`（草稿时可以改） |
| 业务规则 | 新建 `DataStatus.initial(activate)`；改编码前 `checkCodeChangeable()`；删除前 `checkDeletable()`；批量启用 / 停用用 `IdsRequest`，每条写审计 |
| 接口 | `POST /activate`、`POST /deactivate`（请求体 `{"ids":[...]}`），权限用"编辑" |
| 对外接口 | 返回 `DataStatus`，引用方检查 `isReferenceable()`：只有启用的能被新数据引用 |
| 前端 | `components/status/`：`DataStatusTag` 显示状态、`statusSearchField()` 查询条件、`useDataStatusActions` 启用停用；按钮按 `canDelete / canActivate / canDeactivate` 显示；新建弹窗两个按钮"保存为草稿 / 保存并启用"；编码只在草稿时可改（`codeEditable`） |

### 启用前必填（2026-11-17）

保存草稿时，除了**编码**和**树上的位置**（类型、上级），其他必填项可以先空着；启用时必须填全。照物料写：

| 层 | 做法 |
|---|---|
| 数据库 | "启用前必填"的列允许为空，加约束 `check (status = 'DRAFT' or 列 is not null)`，不完整的数据不可能是启用状态 |
| 实体 | 这些字段加 `updateStrategy = ALWAYS`（草稿可以清空） |
| 入参 | 这些字段**不加** `@NotBlank` / `@NotNull`，只保留长度、格式、范围的校验（填了就要对） |
| 业务规则 | 写一个静态方法 `completeness(实体)`，用 `platform.data.Completeness` 列出启用前必填的字段；新建、修改时 `requireIfNotDraft(状态)`（启用、停用的数据改完也必须完整）；批量启用用 `Completeness.batch()`，有一条不完整整批不启用 |
| 出参 | 查看接口带 `missing`（还没填的字段名），前端显示"待补充" |
| 导入 | 导入为草稿时可以不完整；导入并启用时每一行都要填全，按行号报错 |
| 前端 | `DataStatusTag` 传 `:missing="row.missing"`；表单的星号照常显示，后端返回的字段错误显示在输入框下面 |

## 七、行内编辑：菜单定制

字段少、要一次改很多行、像填表一样的数据用行内编辑（同一张表只用一种风格，默认是弹窗）。照菜单定制写：

| 层 | 文件 | 做法 |
|---|---|---|
| 接口 | `platform/menu/MenuOverrideController.java` | 一次保存多行（`PUT`，请求体 `rows`），每行带打开页面时的版本号（新行为 null） |
| 业务规则 | `platform/menu/MenuOverrideService.java` | 逐行比对版本号，任何一行冲突整批回滚；改回和默认一样的行直接删除 |
| 前端 | `views/platform/menu/menuRows.ts`、`MenuCustomizationView.vue` | 保存每行打开时的样子，只提交改过的行（dirty），改过的行显示"未保存" |

行内编辑的权限规则：

| 界面元素 | 什么时候显示或可用 |
|---|---|
| "添加行"按钮 | 有**新增**权限 |
| 新加的行（还没保存） | 有**新增**权限就能填写 |
| 已有的行 | 有**编辑**权限才能修改，否则只读 |
| 行上的删除图标 | 有**删除**权限 |
| "保存"按钮 | 新增、编辑、删除有其一就显示；后端逐行按"新行看新增、改行看编辑、删行看删除"检查 |

## 八、由代码声明、客户只改值的配置类功能

系统配置、字典、编码规则、菜单都是同一个思路：**代码声明有哪些，客户只能改值，数据库只存改过的部分**。新模块需要时：

| 需要 | 在模块里声明 | 读取 | 翻译键 |
|---|---|---|---|
| 一组配置项 | `ConfigGroup` Bean（同时声明它的 `PermissionGroup`，例如 `<模块>.config`） | `SystemConfig` | `config.group/section/item/hint/option.*` |
| 字典 | `Dictionary.system(...)` 或 `Dictionary.business(...)` Bean，加 `<模块>.dict` 权限；业务字典可以带初始值 `Dictionary.business(编码, List.of(...))`，名称写 `dict.value.<编码>.<值>`，第一次启动时建好 | `Dictionaries`；前端 `t(dictKey(...))` | `dict.name/hint.<编码>`、`dict.value.<编码>.<值>` |
| 自动编号 | `CodeRule` Bean，加 `<模块>.codeRule` 权限 | `CodeGenerator.next(编码)` | `codeRule.name/hint.<编码>` |
| 菜单 | 前端 `layouts/menu.ts` 加一项（`key` 定了不要改），放在一级模块或二级模块下（最多三级），路由 `meta.key` 一致 | — | `nav.*` |

名称漏写时 `PermissionCatalogTests`、`ConfigApiTests`、`DictionaryApiTests` 会失败。测试专用的声明放在 `mes-server` 测试里的 `TestDeclarations.java`。
