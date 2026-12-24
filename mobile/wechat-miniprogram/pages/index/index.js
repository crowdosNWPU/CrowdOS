// Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
// Licensed under the Apache License, Version 2.0 (the "License");

const app = getApp()

function buildWorkerUrl(origin, params) {
  const cleanOrigin = String(origin || '').trim().replace(/\/+$/, '')
  if (!cleanOrigin) {
    return ''
  }
  const pairs = ['mp=wechat']
  if (params.workspace) {
    pairs.push(`workspace=${encodeURIComponent(params.workspace)}`)
  }
  if (params.inviteCode) {
    pairs.push(`inviteCode=${encodeURIComponent(params.inviteCode)}`)
  }
  if (params.passcode) {
    pairs.push(`passcode=${encodeURIComponent(params.passcode)}`)
  }
  if (params.lat && params.lng) {
    pairs.push(`mpLat=${encodeURIComponent(params.lat)}`)
    pairs.push(`mpLng=${encodeURIComponent(params.lng)}`)
  }
  return `${cleanOrigin}/worker?${pairs.join('&')}`
}

Page({
  data: {
    workerUrl: '',
    loadError: '',
    locationNotice: '',
    workspace: 'ws-default',
    inviteCode: '',
    passcode: '',
    lastWebMessages: []
  },

  onLoad(options) {
    const query = options || {}
    const workspace = query.workspace
      ? decodeURIComponent(query.workspace)
      : app.globalData.defaultWorkspace
    const inviteCode = query.inviteCode
      ? decodeURIComponent(query.inviteCode)
      : app.globalData.defaultInviteCode
    const passcode = query.passcode
      ? decodeURIComponent(query.passcode)
      : app.globalData.defaultPasscode
    const origin =
      query.origin && /^https?:\/\//i.test(decodeURIComponent(query.origin))
        ? decodeURIComponent(query.origin)
        : app.globalData.serverOrigin

    this._origin = origin
    const workerUrl = buildWorkerUrl(origin, { workspace, inviteCode, passcode })
    this.setData({
      workerUrl,
      workspace,
      inviteCode,
      passcode,
      loadError: workerUrl ? '' : '请在 app.js 中设置有效的 serverOrigin'
    })

    this.checkLocationFallbackNotice()
  },

  /**
   * Probes WeChat native location capability via wx.getLocation and surfaces a
   * non-blocking guidance notice when permission is denied or unavailable.
   */
  checkLocationFallbackNotice() {
    if (typeof wx === 'undefined' || typeof wx.getLocation !== 'function') {
      return
    }
    wx.getLocation({
      type: 'wgs84',
      success: (res) => {
        this._lastLocation = { lat: res.latitude, lng: res.longitude }
        this.setData({ locationNotice: '' })
      },
      fail: (err) => {
        const errMsg = (err && err.errMsg) || ''
        const notice =
          errMsg.includes('auth deny') || errMsg.includes('authorize')
            ? '定位权限未开启：外场地理围栏打卡需要定位，请点击右上角「··· → 设置」允许位置信息，或在 H5 内手动校对坐标。'
            : '微信原生 wx.getLocation 暂不可用，采集端将自动回退至浏览器 H5 定位或手动选点模式。'
        this.setData({ locationNotice: notice })
        if (errMsg.includes('auth deny') || errMsg.includes('authorize')) {
          wx.showToast({
            title: '未授权定位，将使用H5/手动模式',
            icon: 'none',
            duration: 2800
          })
        }
      }
    })
  },

  onWebLoad() {
    this.setData({ loadError: '' })
  },

  onWebMessage(event) {
    const messages = (event && event.detail && event.detail.data) || []
    this.setData({ lastWebMessages: messages })
    const latest = messages.length > 0 ? messages[messages.length - 1] : null
    if (latest && latest.type === 'REQUEST_LOCATION_FALLBACK') {
      this.onCheckLocation()
    }
  },

  onWebError(event) {
    const detail = (event && event.detail) || {}
    const reason =
      detail.errMsg ||
      '加载 CrowdOS 采集页失败，请检查服务器 HTTPS 证书与小程序业务域名白名单配置。'
    this.setData({ loadError: reason })
  },

  onRetry() {
    const { workspace, inviteCode, passcode } = this.data
    const loc = this._lastLocation || {}
    const nextUrl = buildWorkerUrl(this._origin || app.globalData.serverOrigin, {
      workspace,
      inviteCode,
      passcode,
      lat: loc.lat,
      lng: loc.lng
    })
    this.setData({
      loadError: '',
      workerUrl: nextUrl
    })
  },

  onCheckLocation() {
    if (typeof wx === 'undefined' || typeof wx.openSetting !== 'function') {
      return
    }
    wx.getSetting({
      success: (res) => {
        const granted = Boolean(res.authSetting && res.authSetting['scope.userLocation'])
        if (granted) {
          this.checkLocationFallbackNotice()
          wx.showToast({ title: '定位权限已就绪', icon: 'success' })
          return
        }
        wx.showModal({
          title: '需要位置权限',
          content: '开启微信定位后可提升地理围栏核验与轨迹上报精度；若不开启，也可继续在页面内手动定位。',
          confirmText: '前往设置',
          cancelText: '暂不开启',
          success: (modalRes) => {
            if (modalRes.confirm) {
              wx.openSetting({
                success: () => this.checkLocationFallbackNotice()
              })
            }
          }
        })
      }
    })
  },

  onShareAppMessage() {
    const { workspace, inviteCode } = this.data
    const query = [
      workspace ? `workspace=${encodeURIComponent(workspace)}` : '',
      inviteCode ? `inviteCode=${encodeURIComponent(inviteCode)}` : ''
    ]
      .filter(Boolean)
      .join('&')
    return {
      title: 'CrowdOS 外场众包采集任务',
      path: `/pages/index/index${query ? `?${query}` : ''}`
    }
  }
})
