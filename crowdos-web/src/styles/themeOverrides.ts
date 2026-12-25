import type { GlobalThemeOverrides } from 'naive-ui'
import type { ThemeMode } from '@/types/crowdos'

const FONT_SANS =
  "'Inter', 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei', 'Segoe UI', system-ui, -apple-system, sans-serif"
const FONT_MONO =
  "'JetBrains Mono', 'Cascadia Code', 'SFMono-Regular', 'Consolas', ui-monospace, monospace"

/**
 * Unified CrowdOS v1.8.1 Light / Dark Naive UI theme overrides.
 *
 * Eliminates the default Naive UI gray vs Tailwind slate color clash by
 * aligning every surface, input, modal, popover, table, and border token
 * with CSS custom properties in src/styles/main.css.
 */
export const lightThemeOverrides: GlobalThemeOverrides = {
  common: {
    fontFamily: FONT_SANS,
    fontFamilyMono: FONT_MONO,
    primaryColor: '#2563eb',
    primaryColorHover: '#1d4ed8',
    primaryColorPressed: '#1e40af',
    primaryColorSuppl: '#3b82f6',
    infoColor: '#0284c7',
    infoColorHover: '#0369a1',
    infoColorPressed: '#075985',
    infoColorSuppl: '#0ea5e9',
    successColor: '#059669',
    successColorHover: '#047857',
    successColorPressed: '#065f46',
    successColorSuppl: '#10b981',
    warningColor: '#d97706',
    warningColorHover: '#b45309',
    warningColorPressed: '#92400e',
    warningColorSuppl: '#f59e0b',
    errorColor: '#dc2626',
    errorColorHover: '#b91c1c',
    errorColorPressed: '#991b1b',
    errorColorSuppl: '#ef4444',
    bodyColor: '#f6f7f9',
    cardColor: '#ffffff',
    modalColor: '#ffffff',
    popoverColor: '#ffffff',
    tableColor: '#ffffff',
    tableHeaderColor: '#f8fafc',
    tableColorHover: '#f8fafc',
    inputColor: '#f8fafc',
    inputColorDisabled: '#f1f5f9',
    actionColor: '#f8fafc',
    hoverColor: '#f1f5f9',
    borderColor: 'rgba(15, 23, 42, 0.09)',
    dividerColor: 'rgba(15, 23, 42, 0.075)',
    textColorBase: '#0f172a',
    textColor1: '#0f172a',
    textColor2: '#334155',
    textColor3: '#64748b',
    placeholderColor: '#94a3b8',
    borderRadius: '12px',
    borderRadiusSmall: '9px',
    boxShadow1: '0 1px 2px rgba(15, 23, 42, 0.04), 0 1px 3px rgba(15, 23, 42, 0.03)',
    boxShadow2: '0 10px 30px -10px rgba(15, 23, 42, 0.12), 0 4px 12px -4px rgba(15, 23, 42, 0.06)',
    boxShadow3: '0 24px 60px -16px rgba(15, 23, 42, 0.18), 0 8px 20px -8px rgba(15, 23, 42, 0.08)'
  },
  Card: {
    borderRadius: '18px',
    borderColor: 'rgba(15, 23, 42, 0.085)',
    color: '#ffffff',
    colorEmbedded: '#f8fafc',
    paddingSmall: '16px 18px',
    paddingMedium: '20px 22px',
    titleFontWeight: '600',
    titleTextColor: '#0f172a'
  },
  Button: {
    borderRadiusSmall: '10px',
    borderRadiusMedium: '11px',
    borderRadiusLarge: '12px',
    borderRadiusTiny: '8px',
    fontWeight: '500',
    fontWeightStrong: '600'
  },
  Input: {
    borderRadius: '11px',
    color: '#f8fafc',
    colorFocus: '#ffffff',
    border: '1px solid rgba(15, 23, 42, 0.10)',
    borderHover: '1px solid rgba(37, 99, 235, 0.45)',
    borderFocus: '1px solid #2563eb',
    boxShadowFocus: '0 0 0 3px rgba(37, 99, 235, 0.14)'
  },
  Select: {
    peers: {
      InternalSelection: {
        borderRadius: '11px',
        color: '#f8fafc',
        colorActive: '#ffffff',
        border: '1px solid rgba(15, 23, 42, 0.10)',
        borderHover: '1px solid rgba(37, 99, 235, 0.45)',
        borderActive: '1px solid #2563eb',
        boxShadowActive: '0 0 0 3px rgba(37, 99, 235, 0.14)'
      },
      InternalSelectMenu: {
        borderRadius: '14px',
        color: '#ffffff'
      }
    }
  },
  Tabs: {
    tabBorderRadius: '10px',
    colorSegment: '#f1f4f8',
    tabColorSegment: '#ffffff',
    tabFontWeightActive: '600',
    tabGapSmallLine: '22px',
    tabGapMediumLine: '26px',
    barColor: '#2563eb'
  },
  Tag: {
    borderRadius: '8px',
    fontWeightStrong: '600'
  },
  Modal: {
    borderRadius: '20px',
    color: '#ffffff'
  },
  Drawer: {
    color: '#ffffff',
    headerBorderBottom: '1px solid rgba(15, 23, 42, 0.08)',
    footerBorderTop: '1px solid rgba(15, 23, 42, 0.08)'
  },
  Dropdown: {
    borderRadius: '14px',
    padding: '6px',
    optionBorderRadius: '9px'
  },
  DataTable: {
    borderRadius: '14px',
    thColor: '#f8fafc',
    tdColor: '#ffffff',
    tdColorHover: '#f8fafc',
    borderColor: 'rgba(15, 23, 42, 0.07)'
  },
  Alert: {
    borderRadius: '14px'
  }
}

export const darkThemeOverrides: GlobalThemeOverrides = {
  common: {
    fontFamily: FONT_SANS,
    fontFamilyMono: FONT_MONO,
    primaryColor: '#3b82f6',
    primaryColorHover: '#60a5fa',
    primaryColorPressed: '#2563eb',
    primaryColorSuppl: '#38bdf8',
    infoColor: '#38bdf8',
    infoColorHover: '#7dd3fc',
    infoColorPressed: '#0284c7',
    infoColorSuppl: '#0ea5e9',
    successColor: '#10b981',
    successColorHover: '#34d399',
    successColorPressed: '#059669',
    successColorSuppl: '#34d399',
    warningColor: '#f59e0b',
    warningColorHover: '#fbbf24',
    warningColorPressed: '#d97706',
    warningColorSuppl: '#fbbf24',
    errorColor: '#f87171',
    errorColorHover: '#fca5a5',
    errorColorPressed: '#ef4444',
    errorColorSuppl: '#ef4444',
    bodyColor: '#0b0d12',
    cardColor: '#13161f',
    modalColor: '#151924',
    popoverColor: '#181d2a',
    tableColor: '#13161f',
    tableHeaderColor: '#181c27',
    tableColorHover: '#1a202e',
    inputColor: '#181c27',
    inputColorDisabled: '#13161f',
    actionColor: '#181c27',
    hoverColor: '#1d2332',
    borderColor: 'rgba(255, 255, 255, 0.09)',
    dividerColor: 'rgba(255, 255, 255, 0.075)',
    textColorBase: '#f1f5f9',
    textColor1: '#f1f5f9',
    textColor2: '#cbd5e1',
    textColor3: '#94a3b8',
    placeholderColor: '#64748b',
    borderRadius: '12px',
    borderRadiusSmall: '9px',
    boxShadow1: '0 1px 2px rgba(0, 0, 0, 0.28)',
    boxShadow2: '0 14px 36px -10px rgba(0, 0, 0, 0.50)',
    boxShadow3: '0 28px 64px -16px rgba(0, 0, 0, 0.68)'
  },
  Card: {
    borderRadius: '18px',
    borderColor: 'rgba(255, 255, 255, 0.085)',
    color: '#13161f',
    colorEmbedded: '#181c27',
    paddingSmall: '16px 18px',
    paddingMedium: '20px 22px',
    titleFontWeight: '600',
    titleTextColor: '#f1f5f9'
  },
  Button: {
    borderRadiusSmall: '10px',
    borderRadiusMedium: '11px',
    borderRadiusLarge: '12px',
    borderRadiusTiny: '8px',
    fontWeight: '500',
    fontWeightStrong: '600'
  },
  Input: {
    borderRadius: '11px',
    color: '#181c27',
    colorFocus: '#1b202d',
    border: '1px solid rgba(255, 255, 255, 0.09)',
    borderHover: '1px solid rgba(59, 130, 246, 0.55)',
    borderFocus: '1px solid #3b82f6',
    boxShadowFocus: '0 0 0 3px rgba(59, 130, 246, 0.22)'
  },
  Select: {
    peers: {
      InternalSelection: {
        borderRadius: '11px',
        color: '#181c27',
        colorActive: '#1b202d',
        border: '1px solid rgba(255, 255, 255, 0.09)',
        borderHover: '1px solid rgba(59, 130, 246, 0.55)',
        borderActive: '1px solid #3b82f6',
        boxShadowActive: '0 0 0 3px rgba(59, 130, 246, 0.22)'
      },
      InternalSelectMenu: {
        borderRadius: '14px',
        color: '#181d2a'
      }
    }
  },
  Tabs: {
    tabBorderRadius: '10px',
    colorSegment: '#181c27',
    tabColorSegment: '#222838',
    tabFontWeightActive: '600',
    tabGapSmallLine: '22px',
    tabGapMediumLine: '26px',
    barColor: '#3b82f6'
  },
  Tag: {
    borderRadius: '8px',
    fontWeightStrong: '600'
  },
  Modal: {
    borderRadius: '20px',
    color: '#151924'
  },
  Drawer: {
    color: '#13161f',
    headerBorderBottom: '1px solid rgba(255, 255, 255, 0.08)',
    footerBorderTop: '1px solid rgba(255, 255, 255, 0.08)'
  },
  Dropdown: {
    borderRadius: '14px',
    color: '#181d2a',
    padding: '6px',
    optionBorderRadius: '9px'
  },
  DataTable: {
    borderRadius: '14px',
    thColor: '#181c27',
    tdColor: '#13161f',
    tdColorHover: '#1a202e',
    borderColor: 'rgba(255, 255, 255, 0.075)'
  },
  Alert: {
    borderRadius: '14px'
  }
}

export function getCrowdOSThemeOverrides(mode: ThemeMode): GlobalThemeOverrides {
  return mode === 'dark' ? darkThemeOverrides : lightThemeOverrides
}
