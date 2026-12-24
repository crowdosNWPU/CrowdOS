// Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
// Licensed under the Apache License, Version 2.0 (the "License");

App({
  globalData: {
    /**
     * Configure your production CrowdOS HTTPS origin here (must have ICP filing
     * and be whitelisted under WeChat MP Console -> 业务域名).
     * Example: 'https://crowdos.example.com'
     */
    serverOrigin: 'https://crowdos.example.com',
    defaultWorkspace: 'ws-default',
    defaultInviteCode: '',
    defaultPasscode: ''
  },

  onLaunch(options) {
    const query = (options && options.query) || {}
    if (query.origin && /^https?:\/\//i.test(query.origin)) {
      this.globalData.serverOrigin = decodeURIComponent(query.origin).replace(/\/+$/, '')
    }
    if (query.workspace) {
      this.globalData.defaultWorkspace = decodeURIComponent(query.workspace)
    }
    if (query.inviteCode) {
      this.globalData.defaultInviteCode = decodeURIComponent(query.inviteCode)
    }
    if (query.passcode) {
      this.globalData.defaultPasscode = decodeURIComponent(query.passcode)
    }
  }
})
