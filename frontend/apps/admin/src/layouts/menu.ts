// 左侧菜单。最多三级：一级模块 → 二级模块 → 页面；二级模块不是必须的，一级模块下可以直接放页面。
// 没有权限的菜单项自动隐藏；一个模块下的内容全部隐藏时，模块也隐藏。
// key 是菜单的固定编码：菜单定制（客户改名、隐藏、排序、换模块）和页面使用统计都靠它，定了以后不要改。
// 路由的 meta.key 要和这里的 key 一致。
export interface MenuItem {
  kind: 'item'
  key: string
  title: string
  path: string
  permission?: string
}

export interface MenuGroup {
  kind: 'group'
  key: string
  title: string
  /** 一级模块下可以放二级模块和页面；二级模块下只能放页面 */
  children: MenuNode[]
}

export type MenuNode = MenuGroup | MenuItem

/** 菜单定制页面自己的编码：它不能被隐藏 */
export const MENU_CUSTOMIZATION_KEY = 'platform.menu'

const item = (key: string, title: string, path: string, permission?: string): MenuItem => ({
  kind: 'item',
  key,
  title,
  path,
  permission,
})
const group = (key: string, title: string, children: MenuNode[]): MenuGroup => ({ kind: 'group', key, title, children })

export const MENU: MenuGroup[] = [
  // 基础数据：六个二级模块（2026-11-17 决策）——工厂模型、产品与物料、工艺、设备、人员与班组、业务伙伴，陆续加入
  group('masterdata', 'nav.masterdata', [
    group('masterdata.factory', 'nav.factoryModel', [
      item('masterdata.plant', 'nav.plant', '/masterdata/plant', 'masterdata.plant.read'),
      item('masterdata.envZone', 'nav.envZone', '/masterdata/env-zones', 'masterdata.envZone.read'),
    ]),
    // 产品和物料是同一张物料表，页面分两个入口（产品：成品、半成品；物料：采购件），权限共用物料的
    group('masterdata.productMaterial', 'nav.productMaterial', [
      item('masterdata.product', 'nav.product', '/masterdata/products', 'masterdata.material.read'),
      item('masterdata.material', 'nav.material', '/masterdata/materials', 'masterdata.material.read'),
      item('masterdata.materialGroup', 'nav.materialGroup', '/masterdata/material-groups', 'masterdata.materialGroup.read'),
      item('masterdata.uom', 'nav.uom', '/masterdata/uoms', 'masterdata.uom.read'),
    ]),
    group('masterdata.process', 'nav.process', [
      item('masterdata.operation', 'nav.operation', '/masterdata/operations', 'masterdata.operation.read'),
      item('masterdata.route', 'nav.route', '/masterdata/routes', 'masterdata.route.read'),
      item('masterdata.bom', 'nav.bom', '/masterdata/boms', 'masterdata.bom.read'),
      item('masterdata.processStandard', 'nav.processStandard', '/masterdata/process-standards', 'masterdata.processStandard.read'),
      item('masterdata.recipe', 'nav.recipe', '/masterdata/recipes', 'masterdata.recipe.read'),
    ]),
    // 设备管理：设备型号、设备台账；以后加运行状态、BOE、备件
    group('masterdata.equipment', 'nav.equipment', [
      item('masterdata.equipmentModel', 'nav.equipmentModel', '/masterdata/equipment-models', 'masterdata.equipmentModel.read'),
      item('masterdata.equipmentLedger', 'nav.equipmentLedger', '/masterdata/equipment', 'masterdata.equipment.read'),
      item('masterdata.feedingPoint', 'nav.feedingPoint', '/masterdata/feeding-points', 'masterdata.feedingPoint.read'),
    ]),
    // 人员与班组（2026-11-22）：班次、班组、人员（含资质）、轮班排班
    group('masterdata.workforce', 'nav.workforce', [
      item('masterdata.shift', 'nav.shift', '/masterdata/shifts', 'masterdata.shift.read'),
      item('masterdata.team', 'nav.team', '/masterdata/teams', 'masterdata.team.read'),
      item('masterdata.employee', 'nav.employee', '/masterdata/employees', 'masterdata.employee.read'),
      item('masterdata.roster', 'nav.roster', '/masterdata/roster', 'masterdata.roster.read'),
    ]),
    group('masterdata.partner', 'nav.partner', [
      item('masterdata.customer', 'nav.customer', '/masterdata/customers', 'masterdata.customer.read'),
      item('masterdata.supplier', 'nav.supplier', '/masterdata/suppliers', 'masterdata.supplier.read'),
    ]),
  ]),
  // 计划管理（2026-11-24；2026-11-25 由生产管理改名，生产管理留给生产执行和线边库）：计划、订单、工单、批次；生产日历的数据属于主数据，菜单放在这里
  group('planning', 'nav.planning', [
    item('planning.plan', 'nav.productionPlan', '/planning/plans', 'planning.plan.read'),
    item('planning.order', 'nav.productionOrder', '/planning/orders', 'planning.order.read'),
    item('planning.workOrder', 'nav.workOrder', '/planning/work-orders', 'planning.workOrder.read'),
    item('planning.batch', 'nav.productionBatch', '/planning/batches', 'planning.batch.read'),
    item('planning.calendar', 'nav.productionCalendar', '/planning/calendar', 'masterdata.calendar.read'),
  ]),
  // 生产管理（2026-11-25）：旧系统"生产执行管理"和"生产现场管理"（线边库）合并；设备激活批次、工位终端、物料与线边
  group('production', 'nav.production', [
    item('production.activation', 'nav.equipmentActivation', '/production/activations', 'production.activation.read'),
    // 菜单里是入口页，工位终端本身在新标签页全屏打开（/terminal）
    item('production.terminal', 'nav.stationTerminal', '/production/terminal', 'execution.terminal.use'),
    // 产品全流程追溯（2026-11-29，验证版）：谱系边 + 上料时间窗
    item('production.trace', 'nav.productTrace', '/production/trace', 'execution.trace.read'),
    // 物料与线边（2026-11-26）：线边库存归生产管理（WMS 只管原材料库和成品库），库存记在库存核心（一套账）
    group('production.material', 'nav.lineSideMaterial', [
      item('production.lineWarehouse', 'nav.lineWarehouse', '/production/line-warehouses', 'production.lineWarehouse.read'),
      item('production.pick', 'nav.materialPick', '/production/material-picks', 'production.materialRequest.read'),
      item('production.supplement', 'nav.materialSupplement', '/production/material-supplements', 'production.materialRequest.read'),
      item('production.return', 'nav.materialReturn', '/production/material-returns', 'production.materialRequest.read'),
      item('production.lineStock', 'nav.lineStock', '/production/line-stock', 'production.lineStock.read'),
      item('production.feedingStock', 'nav.feedingStock', '/production/feeding-stock', 'production.feeding.read'),
      item('production.feedingRecord', 'nav.feedingRecord', '/production/feeding-records', 'production.feeding.read'),
      item('production.feedCheck', 'nav.feedCheckRecord', '/production/feed-checks', 'production.feedCheck.read'),
    ]),
  ]),
  // 设备运维（2026-11-26）：工装台账与装机、点检 / 保养 / 校验（同一套计划 → 任务模型）、维修工单、资产履历。
  // 设备本身（型号、台账）在基础数据。
  group('equipment', 'nav.equipmentOps', [
    group('equipment.toolingGroup', 'nav.toolingMgmt', [
      item('equipment.tooling', 'nav.tooling', '/equipment/tooling', 'equipment.tooling.read'),
      item('equipment.toolingPosition', 'nav.toolingPosition', '/equipment/tooling-positions', 'equipment.toolingPosition.read'),
    ]),
    group('equipment.care', 'nav.careMgmt', [
      item('equipment.inspectionTask', 'nav.inspectionTask', '/equipment/inspection-tasks', 'equipment.careTask.read'),
      item('equipment.maintenanceTask', 'nav.maintenanceTask', '/equipment/maintenance-tasks', 'equipment.careTask.read'),
      item('equipment.calibrationTask', 'nav.calibrationTask', '/equipment/calibration-tasks', 'equipment.careTask.read'),
      item('equipment.inspectionPlan', 'nav.inspectionPlan', '/equipment/inspection-plans', 'equipment.carePlan.read'),
      item('equipment.maintenancePlan', 'nav.maintenancePlan', '/equipment/maintenance-plans', 'equipment.carePlan.read'),
      item('equipment.calibrationPlan', 'nav.calibrationPlan', '/equipment/calibration-plans', 'equipment.carePlan.read'),
    ]),
    // 运行状态与停机（2026-11-29）
    group('equipment.downtimeGroup', 'nav.downtimeMgmt', [
      item('equipment.runState', 'nav.runState', '/equipment/run-states', 'equipment.runState.read'),
      item('equipment.downtime', 'nav.downtime', '/equipment/downtimes', 'equipment.downtime.read'),
      item('equipment.downtimeStats', 'nav.downtimeStats', '/equipment/downtime-stats', 'equipment.downtime.read'),
      item('equipment.downtimeReason', 'nav.downtimeReason', '/equipment/downtime-reasons', 'equipment.downtimeReason.read'),
    ]),
    item('equipment.repair', 'nav.repairOrder', '/equipment/repairs', 'equipment.repair.read'),
    item('equipment.assetEvent', 'nav.assetHistory', '/equipment/asset-events', 'equipment.assetEvent.read'),
  ]),
  // 质量管理（2026-11-26）：框架以控制计划为核心；第 1 批是冻结单（代替旧 MARKING）和不良品处置
  group('quality', 'nav.quality', [
    item('quality.hold', 'nav.qualityHold', '/quality/holds', 'quality.hold.read'),
    item('quality.disposition', 'nav.qualityDisposition', '/quality/dispositions', 'quality.disposition.read'),
  ]),
  group('system', 'nav.system', [
    group('system.access', 'nav.access', [
      item('platform.org', 'nav.org', '/platform/org-units', 'platform.org.read'),
      item('platform.user', 'nav.user', '/platform/users', 'platform.user.read'),
      item('platform.role', 'nav.role', '/platform/roles', 'platform.role.read'),
    ]),
    group('system.settings', 'nav.settings', [
      item('platform.site', 'nav.site', '/platform/site', 'platform.site.edit'),
      // 各模块的配置按模块授权（<模块>.config.read），有任何一个模块的查看权限就显示
      item('platform.config', 'nav.config', '/platform/config', '*.config.read'),
      item('platform.security', 'nav.security', '/platform/security', 'platform.security.read'),
      // 字典按模块授权（<模块>.dict.read）
      item('platform.dict', 'nav.dict', '/platform/dicts', '*.dict.read'),
      // 编码规则按模块授权（<模块>.codeRule.read）
      item('platform.codeRule', 'nav.codeRule', '/platform/code-rules', '*.codeRule.read'),
      item(MENU_CUSTOMIZATION_KEY, 'nav.menu', '/platform/menu', 'platform.menu.read'),
    ]),
    // 编码 ops 是它还是一级模块时定的，菜单编码定了就不能改
    group('ops', 'nav.ops', [
      item('platform.session', 'nav.session', '/platform/sessions', 'platform.session.read'),
      item('platform.loginLog', 'nav.loginLog', '/platform/login-logs', 'platform.loginLog.read'),
      item('platform.pageUsage', 'nav.pageUsage', '/platform/page-usage', 'platform.pageUsage.read'),
    ]),
  ]),
]

export interface MenuEntry {
  node: MenuNode
  /** 代码里的上级模块（一级模块为 null） */
  parent: MenuGroup | null
  /** 第几级：一级模块是 1 */
  depth: number
  /** 在上级里的位置（从 0 开始），用来算默认顺序 */
  index: number
}

/** 把菜单树按先序展开成一张表，带上上级、层级和位置。 */
export function walkMenu(menu: MenuGroup[]): MenuEntry[] {
  const result: MenuEntry[] = []
  const visit = (nodes: MenuNode[], parent: MenuGroup | null, depth: number) =>
    nodes.forEach((node, index) => {
      result.push({ node, parent, depth, index })
      if (node.kind === 'group') visit(node.children, node, depth + 1)
    })
  visit(menu, null, 1)
  return result
}

/** 全部菜单项（平铺），页面使用统计用它找出"从来没人打开过的页面"。 */
export const ALL_MENU_ITEMS: MenuItem[] = walkMenu(MENU)
  .map((e) => e.node)
  .filter((n): n is MenuItem => n.kind === 'item')
