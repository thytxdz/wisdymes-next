// 路由。meta.title 是菜单和标签页标题的翻译键；meta.permission 是打开页面需要的权限，没有就显示"无权限"；
// meta.key 是菜单编码（和 layouts/menu.ts 一致），用于菜单定制和页面使用统计。
// 新增页面：在 AdminLayout 的 children 里加一项，再到 layouts/menu.ts 里加菜单。
import { createRouter, createWebHistory } from 'vue-router'
import { setUnauthenticatedHandler } from '@/api/http'
import { pageUsageApi } from '@/api/pageUsage'
import { useDictStore } from '@/stores/dict'
import { useMenuStore } from '@/stores/menu'
import { useSessionStore } from '@/stores/session'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    permission?: string
    key?: string
    public?: boolean
  }
}

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { public: true } },
    // 工位终端（2026-11-25）：全屏，不带左侧菜单；工位编码可以写在地址里，也可以第一次打开时选
    {
      path: '/terminal/:stationCode?',
      name: 'terminal',
      component: () => import('@/views/production/terminal/TerminalView.vue'),
      meta: { title: 'nav.stationTerminal', permission: 'execution.terminal.use', key: 'production.terminal' },
    },
    {
      path: '/',
      component: () => import('@/layouts/AdminLayout.vue'),
      children: [
        { path: '', name: 'home', component: () => import('@/views/HomeView.vue'), meta: { title: 'nav.home' } },
        {
          // 产品和物料共用一个页面组件，按 scope 区分管理哪几种物料类型
          path: 'masterdata/products',
          name: 'product',
          component: () => import('@/views/masterdata/material/MaterialListView.vue'),
          props: { scope: 'product' },
          meta: { title: 'nav.product', permission: 'masterdata.material.read', key: 'masterdata.product' },
        },
        {
          path: 'masterdata/materials',
          name: 'material',
          component: () => import('@/views/masterdata/material/MaterialListView.vue'),
          props: { scope: 'material' },
          meta: { title: 'nav.material', permission: 'masterdata.material.read', key: 'masterdata.material' },
        },
        {
          path: 'masterdata/material-groups',
          name: 'material-group',
          component: () => import('@/views/masterdata/materialgroup/MaterialGroupListView.vue'),
          meta: { title: 'nav.materialGroup', permission: 'masterdata.materialGroup.read', key: 'masterdata.materialGroup' },
        },
        {
          // 客户和供应商共用一个页面组件，按 kind 区分
          path: 'masterdata/customers',
          name: 'customer',
          component: () => import('@/views/masterdata/partner/PartnerListView.vue'),
          props: { kind: 'customer' },
          meta: { title: 'nav.customer', permission: 'masterdata.customer.read', key: 'masterdata.customer' },
        },
        {
          path: 'masterdata/suppliers',
          name: 'supplier',
          component: () => import('@/views/masterdata/partner/PartnerListView.vue'),
          props: { kind: 'supplier' },
          meta: { title: 'nav.supplier', permission: 'masterdata.supplier.read', key: 'masterdata.supplier' },
        },
        {
          path: 'masterdata/operations',
          name: 'operation',
          component: () => import('@/views/masterdata/operation/OperationListView.vue'),
          meta: { title: 'nav.operation', permission: 'masterdata.operation.read', key: 'masterdata.operation' },
        },
        {
          path: 'masterdata/routes',
          name: 'route',
          component: () => import('@/views/masterdata/route/RouteListView.vue'),
          meta: { title: 'nav.route', permission: 'masterdata.route.read', key: 'masterdata.route' },
        },
        {
          // 编辑页（new 是新建）；菜单编码和列表相同，在"菜单定制"里隐藏列表时编辑页也打不开
          path: 'masterdata/routes/:id',
          name: 'route-edit',
          component: () => import('@/views/masterdata/route/RouteEditView.vue'),
          meta: { title: 'nav.routeEdit', permission: 'masterdata.route.read', key: 'masterdata.route' },
        },
        {
          path: 'masterdata/boms',
          name: 'bom',
          component: () => import('@/views/masterdata/bom/BomListView.vue'),
          meta: { title: 'nav.bom', permission: 'masterdata.bom.read', key: 'masterdata.bom' },
        },
        {
          // 编辑页（new 是新建）；菜单编码和列表相同
          path: 'masterdata/boms/:id',
          name: 'bom-edit',
          component: () => import('@/views/masterdata/bom/BomEditView.vue'),
          meta: { title: 'nav.bomEdit', permission: 'masterdata.bom.read', key: 'masterdata.bom' },
        },
        {
          path: 'masterdata/process-standards',
          name: 'process-standard',
          component: () => import('@/views/masterdata/process/StandardListView.vue'),
          meta: { title: 'nav.processStandard', permission: 'masterdata.processStandard.read', key: 'masterdata.processStandard' },
        },
        {
          // 编辑页（new 是新建）；菜单编码和列表相同
          path: 'masterdata/process-standards/:id',
          name: 'process-standard-edit',
          component: () => import('@/views/masterdata/process/StandardEditView.vue'),
          meta: { title: 'nav.processStandardEdit', permission: 'masterdata.processStandard.read', key: 'masterdata.processStandard' },
        },
        {
          path: 'masterdata/recipes',
          name: 'recipe',
          component: () => import('@/views/masterdata/process/RecipeListView.vue'),
          meta: { title: 'nav.recipe', permission: 'masterdata.recipe.read', key: 'masterdata.recipe' },
        },
        {
          // 编辑页（new 是新建，?type= 指定类型）；菜单编码和列表相同
          path: 'masterdata/recipes/:id',
          name: 'recipe-edit',
          component: () => import('@/views/masterdata/process/RecipeEditView.vue'),
          meta: { title: 'nav.recipeEdit', permission: 'masterdata.recipe.read', key: 'masterdata.recipe' },
        },
        {
          path: 'masterdata/equipment-models',
          name: 'equipment-model',
          component: () => import('@/views/masterdata/equipment/EquipmentModelListView.vue'),
          meta: { title: 'nav.equipmentModel', permission: 'masterdata.equipmentModel.read', key: 'masterdata.equipmentModel' },
        },
        {
          path: 'masterdata/equipment',
          name: 'equipment',
          component: () => import('@/views/masterdata/equipment/EquipmentListView.vue'),
          meta: { title: 'nav.equipmentLedger', permission: 'masterdata.equipment.read', key: 'masterdata.equipmentLedger' },
        },
        {
          path: 'masterdata/feeding-points',
          name: 'feeding-point',
          component: () => import('@/views/masterdata/equipment/FeedingPointListView.vue'),
          meta: { title: 'nav.feedingPoint', permission: 'masterdata.feedingPoint.read', key: 'masterdata.feedingPoint' },
        },
        {
          path: 'masterdata/shifts',
          name: 'shift',
          component: () => import('@/views/masterdata/workforce/ShiftListView.vue'),
          meta: { title: 'nav.shift', permission: 'masterdata.shift.read', key: 'masterdata.shift' },
        },
        {
          path: 'masterdata/teams',
          name: 'team',
          component: () => import('@/views/masterdata/workforce/TeamListView.vue'),
          meta: { title: 'nav.team', permission: 'masterdata.team.read', key: 'masterdata.team' },
        },
        {
          path: 'masterdata/employees',
          name: 'employee',
          component: () => import('@/views/masterdata/workforce/EmployeeListView.vue'),
          meta: { title: 'nav.employee', permission: 'masterdata.employee.read', key: 'masterdata.employee' },
        },
        // 计划管理（2026-11-24；2026-11-25 改名）：生产计划 → 生产订单 → 生产工单（按 BOM 层级）→ 生产批次；生产日历是主数据
        {
          path: 'planning/plans',
          name: 'planning-plan',
          component: () => import('@/views/planning/plan/PlanListView.vue'),
          meta: { title: 'nav.productionPlan', permission: 'planning.plan.read', key: 'planning.plan' },
        },
        {
          path: 'planning/orders',
          name: 'planning-order',
          component: () => import('@/views/planning/order/OrderListView.vue'),
          meta: { title: 'nav.productionOrder', permission: 'planning.order.read', key: 'planning.order' },
        },
        {
          path: 'planning/orders/:id',
          name: 'planning-order-detail',
          component: () => import('@/views/planning/order/OrderDetailView.vue'),
          meta: { title: 'nav.productionOrderDetail', permission: 'planning.order.read', key: 'planning.order' },
        },
        {
          path: 'planning/work-orders',
          name: 'work-order',
          component: () => import('@/views/planning/workorder/WorkOrderListView.vue'),
          meta: { title: 'nav.workOrder', permission: 'planning.workOrder.read', key: 'planning.workOrder' },
        },
        {
          path: 'planning/work-orders/:id',
          name: 'work-order-detail',
          component: () => import('@/views/planning/workorder/WorkOrderDetailView.vue'),
          meta: { title: 'nav.workOrderDetail', permission: 'planning.workOrder.read', key: 'planning.workOrder' },
        },
        {
          path: 'planning/batches',
          name: 'planning-batch',
          component: () => import('@/views/planning/batch/BatchListView.vue'),
          meta: { title: 'nav.productionBatch', permission: 'planning.batch.read', key: 'planning.batch' },
        },
        {
          path: 'planning/calendar',
          name: 'planning-calendar',
          component: () => import('@/views/planning/calendar/CalendarView.vue'),
          meta: { title: 'nav.productionCalendar', permission: 'masterdata.calendar.read', key: 'planning.calendar' },
        },
        // 生产管理（2026-11-25）：设备激活批次
        {
          path: 'production/activations',
          name: 'production-activation',
          component: () => import('@/views/production/activation/ActivationListView.vue'),
          meta: { title: 'nav.equipmentActivation', permission: 'production.activation.read', key: 'production.activation' },
        },
        // 物料与线边（2026-11-26）
        {
          path: 'production/line-warehouses',
          name: 'production-line-warehouse',
          component: () => import('@/views/production/material/LineWarehouseListView.vue'),
          meta: { title: 'nav.lineWarehouse', permission: 'production.lineWarehouse.read', key: 'production.lineWarehouse' },
        },
        {
          path: 'production/material-picks',
          name: 'production-pick',
          component: () => import('@/views/production/material/MaterialRequestListView.vue'),
          props: { scope: 'pick' },
          meta: { title: 'nav.materialPick', permission: 'production.materialRequest.read', key: 'production.pick' },
        },
        {
          path: 'production/material-supplements',
          name: 'production-supplement',
          component: () => import('@/views/production/material/MaterialRequestListView.vue'),
          props: { scope: 'supplement' },
          meta: { title: 'nav.materialSupplement', permission: 'production.materialRequest.read', key: 'production.supplement' },
        },
        {
          path: 'production/material-returns',
          name: 'production-return',
          component: () => import('@/views/production/material/MaterialRequestListView.vue'),
          props: { scope: 'return' },
          meta: { title: 'nav.materialReturn', permission: 'production.materialRequest.read', key: 'production.return' },
        },
        {
          path: 'production/line-stock',
          name: 'production-line-stock',
          component: () => import('@/views/production/material/LineStockView.vue'),
          meta: { title: 'nav.lineStock', permission: 'production.lineStock.read', key: 'production.lineStock' },
        },
        // 上料（2026-11-26）：上料点库存、投料记录、投料拦截记录
        {
          path: 'production/feeding-stock',
          name: 'production-feeding-stock',
          component: () => import('@/views/production/feeding/FeedingLoadListView.vue'),
          props: { scope: 'current' },
          meta: { title: 'nav.feedingStock', permission: 'production.feeding.read', key: 'production.feedingStock' },
        },
        {
          path: 'production/feeding-records',
          name: 'production-feeding-record',
          component: () => import('@/views/production/feeding/FeedingLoadListView.vue'),
          props: { scope: 'history' },
          meta: { title: 'nav.feedingRecord', permission: 'production.feeding.read', key: 'production.feedingRecord' },
        },
        {
          path: 'production/feed-checks',
          name: 'production-feed-check',
          component: () => import('@/views/production/feeding/FeedCheckRecordView.vue'),
          meta: { title: 'nav.feedCheckRecord', permission: 'production.feedCheck.read', key: 'production.feedCheck' },
        },
        {
          path: 'equipment/tooling',
          name: 'equipment-tooling',
          component: () => import('@/views/equipment/ToolingListView.vue'),
          meta: { title: 'nav.tooling', permission: 'equipment.tooling.read', key: 'equipment.tooling' },
        },
        {
          path: 'equipment/tooling-positions',
          name: 'equipment-tooling-position',
          component: () => import('@/views/equipment/ToolingPositionView.vue'),
          meta: { title: 'nav.toolingPosition', permission: 'equipment.toolingPosition.read', key: 'equipment.toolingPosition' },
        },
        {
          path: 'equipment/inspection-plans',
          name: 'equipment-inspection-plan',
          component: () => import('@/views/equipment/CarePlanListView.vue'),
          props: { kind: 'INSPECTION' },
          meta: { title: 'nav.inspectionPlan', permission: 'equipment.carePlan.read', key: 'equipment.inspectionPlan' },
        },
        {
          path: 'equipment/inspection-tasks',
          name: 'equipment-inspection-task',
          component: () => import('@/views/equipment/CareTaskListView.vue'),
          props: { kind: 'INSPECTION' },
          meta: { title: 'nav.inspectionTask', permission: 'equipment.careTask.read', key: 'equipment.inspectionTask' },
        },
        {
          path: 'equipment/maintenance-plans',
          name: 'equipment-maintenance-plan',
          component: () => import('@/views/equipment/CarePlanListView.vue'),
          props: { kind: 'MAINTENANCE' },
          meta: { title: 'nav.maintenancePlan', permission: 'equipment.carePlan.read', key: 'equipment.maintenancePlan' },
        },
        {
          path: 'equipment/maintenance-tasks',
          name: 'equipment-maintenance-task',
          component: () => import('@/views/equipment/CareTaskListView.vue'),
          props: { kind: 'MAINTENANCE' },
          meta: { title: 'nav.maintenanceTask', permission: 'equipment.careTask.read', key: 'equipment.maintenanceTask' },
        },
        {
          path: 'equipment/calibration-plans',
          name: 'equipment-calibration-plan',
          component: () => import('@/views/equipment/CarePlanListView.vue'),
          props: { kind: 'CALIBRATION' },
          meta: { title: 'nav.calibrationPlan', permission: 'equipment.carePlan.read', key: 'equipment.calibrationPlan' },
        },
        {
          path: 'equipment/calibration-tasks',
          name: 'equipment-calibration-task',
          component: () => import('@/views/equipment/CareTaskListView.vue'),
          props: { kind: 'CALIBRATION' },
          meta: { title: 'nav.calibrationTask', permission: 'equipment.careTask.read', key: 'equipment.calibrationTask' },
        },
        {
          path: 'equipment/repairs',
          name: 'equipment-repair',
          component: () => import('@/views/equipment/RepairListView.vue'),
          meta: { title: 'nav.repairOrder', permission: 'equipment.repair.read', key: 'equipment.repair' },
        },
        {
          path: 'equipment/run-states',
          name: 'equipment-run-state',
          component: () => import('@/views/equipment/downtime/RunStateBoardView.vue'),
          meta: { title: 'nav.runState', permission: 'equipment.runState.read', key: 'equipment.runState' },
        },
        {
          path: 'equipment/downtimes',
          name: 'equipment-downtime',
          component: () => import('@/views/equipment/downtime/DowntimeListView.vue'),
          meta: { title: 'nav.downtime', permission: 'equipment.downtime.read', key: 'equipment.downtime' },
        },
        {
          path: 'equipment/downtime-stats',
          name: 'equipment-downtime-stats',
          component: () => import('@/views/equipment/downtime/DowntimeStatsView.vue'),
          meta: { title: 'nav.downtimeStats', permission: 'equipment.downtime.read', key: 'equipment.downtimeStats' },
        },
        {
          path: 'equipment/downtime-reasons',
          name: 'equipment-downtime-reason',
          component: () => import('@/views/equipment/downtime/DowntimeReasonView.vue'),
          meta: { title: 'nav.downtimeReason', permission: 'equipment.downtimeReason.read', key: 'equipment.downtimeReason' },
        },
        {
          path: 'quality/holds',
          name: 'quality-hold',
          component: () => import('@/views/quality/HoldListView.vue'),
          meta: { title: 'nav.qualityHold', permission: 'quality.hold.read', key: 'quality.hold' },
        },
        {
          path: 'quality/dispositions',
          name: 'quality-disposition',
          component: () => import('@/views/quality/DispositionView.vue'),
          meta: { title: 'nav.qualityDisposition', permission: 'quality.disposition.read', key: 'quality.disposition' },
        },
        {
          path: 'equipment/asset-events',
          name: 'equipment-asset-event',
          component: () => import('@/views/equipment/AssetEventView.vue'),
          meta: { title: 'nav.assetHistory', permission: 'equipment.assetEvent.read', key: 'equipment.assetEvent' },
        },
        {
          path: 'production/trace',
          name: 'production-trace',
          component: () => import('@/views/production/trace/TraceView.vue'),
          meta: { title: 'nav.productTrace', permission: 'execution.trace.read', key: 'production.trace' },
        },
        {
          path: 'production/terminal',
          name: 'production-terminal',
          component: () => import('@/views/production/terminal/TerminalLauncherView.vue'),
          meta: { title: 'nav.stationTerminal', permission: 'execution.terminal.use', key: 'production.terminal' },
        },
        {
          path: 'masterdata/roster',
          name: 'roster',
          component: () => import('@/views/masterdata/workforce/RosterView.vue'),
          meta: { title: 'nav.roster', permission: 'masterdata.roster.read', key: 'masterdata.roster' },
        },
        {
          path: 'masterdata/uoms',
          name: 'uom',
          component: () => import('@/views/masterdata/uom/UomListView.vue'),
          meta: { title: 'nav.uom', permission: 'masterdata.uom.read', key: 'masterdata.uom' },
        },
        {
          path: 'masterdata/plant',
          name: 'plant',
          component: () => import('@/views/masterdata/plant/PlantStructureView.vue'),
          meta: { title: 'nav.plant', permission: 'masterdata.plant.read', key: 'masterdata.plant' },
        },
        {
          path: 'masterdata/env-zones',
          name: 'env-zone',
          component: () => import('@/views/masterdata/envzone/EnvZoneListView.vue'),
          meta: { title: 'nav.envZone', permission: 'masterdata.envZone.read', key: 'masterdata.envZone' },
        },
        {
          path: 'platform/site',
          name: 'site',
          component: () => import('@/views/platform/site/SiteSettingsView.vue'),
          // 所有登录用户都能查看工厂信息，有 platform.site.edit 才能修改
          meta: { title: 'nav.site', key: 'platform.site' },
        },
        {
          path: 'platform/org-units',
          name: 'org-unit',
          component: () => import('@/views/platform/org/OrgUnitListView.vue'),
          meta: { title: 'nav.org', permission: 'platform.org.read', key: 'platform.org' },
        },
        {
          path: 'platform/users',
          name: 'user',
          component: () => import('@/views/platform/user/UserListView.vue'),
          meta: { title: 'nav.user', permission: 'platform.user.read', key: 'platform.user' },
        },
        {
          path: 'platform/roles',
          name: 'role',
          component: () => import('@/views/platform/role/RoleListView.vue'),
          meta: { title: 'nav.role', permission: 'platform.role.read', key: 'platform.role' },
        },
        {
          path: 'platform/menu',
          name: 'menu',
          component: () => import('@/views/platform/menu/MenuCustomizationView.vue'),
          meta: { title: 'nav.menu', permission: 'platform.menu.read', key: 'platform.menu' },
        },
        {
          path: 'platform/dicts',
          name: 'dict',
          component: () => import('@/views/platform/dict/DictConfigView.vue'),
          meta: { title: 'nav.dict', permission: '*.dict.read', key: 'platform.dict' },
        },
        {
          path: 'platform/code-rules',
          name: 'code-rule',
          component: () => import('@/views/platform/coderule/CodeRuleView.vue'),
          meta: { title: 'nav.codeRule', permission: '*.codeRule.read', key: 'platform.codeRule' },
        },
        {
          path: 'platform/config',
          name: 'config',
          component: () => import('@/views/platform/config/SystemConfigView.vue'),
          meta: { title: 'nav.config', permission: '*.config.read', key: 'platform.config' },
        },
        {
          path: 'platform/security',
          name: 'security',
          component: () => import('@/views/platform/config/SecuritySettingsView.vue'),
          meta: { title: 'nav.security', permission: 'platform.security.read', key: 'platform.security' },
        },
        {
          path: 'platform/sessions',
          name: 'session',
          component: () => import('@/views/platform/session/OnlineSessionView.vue'),
          meta: { title: 'nav.session', permission: 'platform.session.read', key: 'platform.session' },
        },
        {
          path: 'platform/login-logs',
          name: 'login-log',
          component: () => import('@/views/platform/session/LoginLogView.vue'),
          meta: { title: 'nav.loginLog', permission: 'platform.loginLog.read', key: 'platform.loginLog' },
        },
        {
          path: 'platform/page-usage',
          name: 'page-usage',
          component: () => import('@/views/platform/usage/PageUsageView.vue'),
          meta: { title: 'nav.pageUsage', permission: 'platform.pageUsage.read', key: 'platform.pageUsage' },
        },
        {
          path: 'change-password',
          name: 'change-password',
          component: () => import('@/views/ChangePasswordView.vue'),
          meta: { title: 'password.title' },
        },
        { path: 'forbidden', name: 'forbidden', component: () => import('@/views/ForbiddenView.vue') },
        { path: ':pathMatch(.*)*', name: 'not-found', component: () => import('@/views/NotFoundView.vue') },
      ],
    },
  ],
})

router.beforeEach(async (to) => {
  const session = useSessionStore()
  await session.load()
  if (to.meta.public) return true
  if (!session.me) return { name: 'login', query: { redirect: to.fullPath } }
  // 用初始密码登录（或密码过期）的用户，改密码之前哪里都去不了（后端也会拒绝其他接口）
  if (session.me.mustChangePassword && to.name !== 'change-password') return { name: 'change-password' }
  if (to.meta.permission && !session.can(to.meta.permission)) return { name: 'forbidden' }
  // 在"菜单定制"里被隐藏的页面，直接输入网址也打不开
  const menu = useMenuStore()
  await Promise.all([menu.load(), useDictStore().load()])
  if (to.meta.key && menu.hidden(to.meta.key)) return { name: 'forbidden' }
  return true
})

// 页面使用统计：只告诉后端"这个页面被打开了一次"，不带任何用户信息
router.afterEach((to, from) => {
  if (to.meta.key && to.path !== from.path && useSessionStore().me) pageUsageApi.view(to.meta.key)
})

// 会话失效（服务端返回 401）时回到登录页，并说明原因（被挤下线、被强制下线、长时间没操作）；登录后回到原来的页面
const REASONS: Record<string, string> = {
  'platform.auth.sessionReplaced': 'replaced',
  'platform.auth.sessionTerminated': 'terminated',
  'platform.auth.sessionExpired': 'expired',
}
setUnauthenticatedHandler((code) => {
  const session = useSessionStore()
  session.me = null
  const current = router.currentRoute.value
  if (!current.meta.public) {
    router.push({ name: 'login', query: { redirect: current.fullPath, reason: REASONS[code] } })
  }
})
