// 左侧菜单。没有权限的菜单项自动隐藏；一个分组下的项全部隐藏时，分组也隐藏。
export interface MenuItem {
  title: string
  path: string
  permission?: string
}

export interface MenuGroup {
  title: string
  items: MenuItem[]
}

export const MENU: MenuGroup[] = [
  {
    title: 'nav.masterdata',
    items: [{ title: 'nav.material', path: '/masterdata/materials', permission: 'masterdata.material.read' }],
  },
]
