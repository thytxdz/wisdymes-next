// 流程图的节点组件（泳道等）通过 inject 拿到编辑器和下拉选项，不用一层层传。
import type { ComputedRef, InjectionKey } from 'vue'
import type { FormOptions } from '@/api/route'
import type { RouteEditor } from './routeEditor'
import type { EditBranch } from './routeModel'

export interface RouteContext {
  branches: ComputedRef<EditBranch[]>
  options: ComputedRef<FormOptions>
  editor: RouteEditor
  readonly: ComputedRef<boolean>
}

export const ROUTE_CONTEXT: InjectionKey<RouteContext> = Symbol('route-context')
