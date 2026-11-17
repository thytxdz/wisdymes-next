<script setup lang="ts">
// 菜单定制（行内编辑的样板）：像填表一样直接在表格里改，改完点"保存"一次提交。
// - 可以按语言改名称、隐藏、调整顺序、换上级模块；留空表示用默认值。
//   菜单最多三级：页面可以移到任何模块下，二级模块只能移到别的一级模块下，一级模块不能移动。
// - 隐藏只影响菜单和页面入口，不影响权限：别的页面照常能用这个功能的数据。
// - 改过的行左边有标记；"恢复默认"删除选中行的定制；导出 / 导入用来把测试环境的配置搬到正式环境。
// - 行内编辑的权限规则：只有"编辑"权限能改；没有就是只读。保存时逐行检查版本，有一行被别人改过整批都不保存。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { menuOverrideApi, type MenuOverride } from '@/api/menuOverride'
import { MENU, walkMenu } from '@/layouts/menu'
import { canMoveTo } from '@/layouts/resolveMenu'
import { i18n } from '@/locales'
import { useMenuStore } from '@/stores/menu'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import { buildRows, flatten, isCustomized, isDirty, toPayload, type EditableMenuRow } from './menuRows'

const { t } = useI18n()
const session = useSessionStore()
const menuStore = useMenuStore()
const canEdit = session.can('platform.menu.edit')
const canExport = session.can('platform.menu.export')
const canImport = session.can('platform.menu.import')

const rows = ref<EditableMenuRow[]>([])
const original = ref(new Map<string, EditableMenuRow>())
const selected = ref<EditableMenuRow[]>([])
const saving = ref(false)
const fileInput = ref<HTMLInputElement>()

const dirty = computed(() => flatten(rows.value).filter((r) => isDirty(r, original.value.get(r.key))))
const entries = walkMenu(MENU)
const entryOf = new Map(entries.map((e) => [e.node.key, e]))
/** 模块的完整名称，例如"系统管理 / 系统设置" */
function groupPath(key: string): string {
  const entry = entryOf.get(key)
  if (!entry) return ''
  const name = t(entry.node.title)
  return entry.parent ? `${groupPath(entry.parent.key)} / ${name}` : name
}
/** 这一行可以移到哪些模块下（不超过三级） */
function groupOptions(row: EditableMenuRow) {
  const self = entryOf.get(row.key)
  if (!self) return []
  return entries.filter((e) => canMoveTo(self, e)).map((e) => ({ value: e.node.key, label: groupPath(e.node.key) }))
}

/** 某种语言下代码里的默认名称（输入框为空时作为提示显示） */
const defaultIn = (key: string, locale: 'zh-CN' | 'en-US') => i18n.global.t(key, {}, { locale })

function apply(list: MenuOverride[]) {
  const overrides = new Map(list.map((o) => [o.menuKey, o]))
  rows.value = buildRows(MENU, overrides)
  original.value = new Map(flatten(buildRows(MENU, overrides)).map((r) => [r.key, r]))
  menuStore.apply(list)
}

async function load() {
  try {
    apply(await menuOverrideApi.list())
  } catch (error) {
    showError(error)
  }
}

async function save() {
  saving.value = true
  try {
    apply(await menuOverrideApi.save(dirty.value.map(toPayload)))
    showSuccess(t('common.saved'))
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

async function restore(keys: string[]) {
  try {
    await ElMessageBox.confirm(
      keys.length ? t('menuCustom.restoreConfirm', { count: keys.length }) : t('menuCustom.restoreAllConfirm'),
      t('common.confirmTitle'),
      { type: 'warning' },
    )
  } catch {
    return
  }
  try {
    apply(await menuOverrideApi.reset(keys))
    showSuccess(t('common.saved'))
  } catch (error) {
    showError(error)
  }
}

async function exportFile() {
  try {
    await menuOverrideApi.exportFile()
  } catch (error) {
    showError(error)
  }
}

async function importFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  try {
    await ElMessageBox.confirm(t('menuCustom.importConfirm'), t('common.confirmTitle'), { type: 'warning' })
    apply(await menuOverrideApi.importFile(JSON.parse(await file.text())))
    showSuccess(t('menuCustom.imported'))
  } catch (error) {
    if (error !== 'cancel') showError(error instanceof SyntaxError ? new Error(t('menuCustom.badFile')) : error)
  }
}

onMounted(load)
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('menuCustom.hint')" class="note" />
    <div class="toolbar">
      <template v-if="canEdit">
        <el-button type="primary" :disabled="dirty.length === 0" :loading="saving" data-test="save" @click="save">
          {{ t('menuCustom.save', { count: dirty.length }) }}
        </el-button>
        <el-button :disabled="dirty.length === 0" @click="load">{{ t('menuCustom.discard') }}</el-button>
        <el-button
          :disabled="selected.length === 0"
          @click="restore(selected.map((r) => r.key))"
        >
          {{ t('menuCustom.restoreSelected') }}
        </el-button>
        <el-button @click="restore([])">{{ t('menuCustom.restoreAll') }}</el-button>
      </template>
      <el-button v-if="canExport" @click="exportFile">{{ t('common.export') }}</el-button>
      <template v-if="canImport">
        <input ref="fileInput" type="file" accept=".json,application/json" hidden @change="importFile" />
        <el-button @click="fileInput?.click()">{{ t('common.import') }}</el-button>
      </template>
    </div>
    <el-table
      :data="rows"
      row-key="key"
      border
      default-expand-all
      :tree-props="{ children: 'children' }"
      @selection-change="(list: EditableMenuRow[]) => (selected = list)"
    >
      <el-table-column v-if="canEdit" type="selection" width="44" />
      <el-table-column :label="t('menuCustom.default')" min-width="180">
        <template #default="{ row }">
          <span :class="{ group: row.kind === 'group' }">{{ t(row.defaultTitle) }}</span>
          <el-tag v-if="isDirty(row, original.get(row.key))" size="small" type="warning" class="tag">
            {{ t('menuCustom.unsaved') }}
          </el-tag>
          <el-tag v-else-if="isCustomized(row)" size="small" class="tag">{{ t('menuCustom.customized') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('menuCustom.titleZh')" min-width="160">
        <template #default="{ row }">
          <el-input v-model="row.zh" :disabled="!canEdit" :placeholder="defaultIn(row.defaultTitle, 'zh-CN')" maxlength="50" />
        </template>
      </el-table-column>
      <el-table-column :label="t('menuCustom.titleEn')" min-width="160">
        <template #default="{ row }">
          <el-input v-model="row.en" :disabled="!canEdit" :placeholder="defaultIn(row.defaultTitle, 'en-US')" maxlength="50" />
        </template>
      </el-table-column>
      <el-table-column :label="t('menuCustom.hidden')" width="80" align="center">
        <template #default="{ row }">
          <el-checkbox v-model="row.hidden" :disabled="!canEdit || row.key === 'platform.menu'" :data-test="`hide-${row.key}`" />
        </template>
      </el-table-column>
      <el-table-column :label="t('menuCustom.order')" width="130">
        <template #default="{ row }">
          <el-input-number
            v-model="row.sortOrder"
            :disabled="!canEdit"
            :min="0"
            :max="99999"
            :placeholder="String(row.defaultOrder)"
            controls-position="right"
            :value-on-clear="null"
            style="width: 100%"
          />
        </template>
      </el-table-column>
      <el-table-column :label="t('menuCustom.group')" width="240">
        <template #default="{ row }">
          <el-select
            v-if="groupOptions(row).length > 0"
            v-model="row.parentKey"
            :disabled="!canEdit"
            clearable
            :placeholder="row.defaultGroup ? groupPath(row.defaultGroup) : ''"
          >
            <el-option v-for="g in groupOptions(row)" :key="g.value" :value="g.value" :label="g.label" />
          </el-select>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>

<style scoped>
.note,
.toolbar {
  margin-block-end: 12px;
}
.group {
  font-weight: 600;
}
.tag {
  margin-inline-start: 6px;
}
</style>
