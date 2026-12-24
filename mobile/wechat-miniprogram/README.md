# CrowdOS Worker — WeChat Mini Program Wrapper (`<web-view>`)

This standalone WeChat Mini Program template hosts the CrowdOS v1.6.0 mobile Worker app (`/worker`) inside a native WeChat `<web-view>` container, enabling zero-install worker onboarding via WeChat scan/share with workspace and invite-code parameter forwarding.

## 1. Import into WeChat DevTools

1. Open **WeChat DevTools (微信开发者工具)** and choose **Import Project (导入项目)**.
2. Select the directory `mobile/wechat-miniprogram/`.
3. Replace `"appid": "touristappid"` in `project.config.json` with your verified **Enterprise / Organization Mini Program AppID** (personal Mini Programs do not support `<web-view>`).
4. Edit `app.js` and set `globalData.serverOrigin` to your CrowdOS HTTPS origin (for example `https://crowdos.example.com`), plus optional `defaultWorkspace` (`ws-default`), `defaultInviteCode`, or `defaultPasscode`.

### Launch Query Parameters

You can generate WeChat Mini Program QR codes or share links targeting specific workspaces and invite codes:

```text
/pages/index/index?workspace=ws-campus&inviteCode=NWPU2026
```

The wrapper automatically builds:

```text
https://crowdos.example.com/worker?mp=wechat&workspace=ws-campus&inviteCode=NWPU2026
```

## 2. Production HTTPS & ICP Domain Whitelist (`业务域名`)

WeChat enforces strict requirements on `<web-view>` targets before release:

1. **HTTPS Only**: The CrowdOS server must be exposed over valid CA-signed TLS (TLS 1.2+, e.g. Nginx/Caddy reverse proxy in front of `crowdos-server`).
2. **ICP Filing (ICP备案)**: The domain name must hold a valid ICP filing in mainland China.
3. **WeChat MP Console Whitelist (`业务域名`)**:
   - Log in to [mp.weixin.qq.com](https://mp.weixin.qq.com/) → **开发管理 → 开发设置 → 业务域名**.
   - Download the domain verification `.txt` file and serve it at `https://<your-domain>/<verify-file>.txt` (for example via your reverse proxy).
   - Add your CrowdOS domain (without `/worker`) to the `业务域名` list.
   - Ensure your CrowdOS server allows iframe/web-view embedding without conflicting `X-Frame-Options: DENY` headers on `/worker`.

## 3. Camera, Microphone & GPS Permission Checklist

- **Camera / Photo Upload**: Inside WeChat `<web-view>`, `<input type="file" accept="image/*" capture="environment">` opens the native WeChat camera/album picker cleanly over HTTPS.
- **Location (`scope.userLocation` & `wx.getLocation`)**:
  - `app.json` declares `requiredPrivateInfos: ["getLocation"]` and `permission["scope.userLocation"]`.
  - Register the `wx.getLocation` privacy declaration in WeChat MP Console (**用户隐私保护指引**).
  - On load, `pages/index/index.js` probes `wx.getLocation({ type: 'wgs84' })`; if the worker declines permission or the API is restricted, it shows a non-blocking fallback notice so the worker can either enable permission or use H5 / manual location pinning.
- **Audio / Noise Metering**: Modern WeChat XWeb supports Web Audio / `getUserMedia` over valid HTTPS; verify on target iOS/Android physical devices before a large campaign.

## 4. LAN Development & Debugging Tips

1. Start CrowdOS locally with HTTPS using `crowdos-server/bin/start-server-https.sh` (or `start-server-https.cmd`) so mobile browsers and WeChat treat the origin as a secure context.
2. Point `app.js` `serverOrigin` to your LAN URL (e.g. `https://192.168.1.100:8443` or `http://192.168.1.100:8080`).
3. In WeChat DevTools → **详情 (Details) → 本地设置 (Local Settings)**, enable:
   - **不校验合法域名、web-view（业务域名）、TLS 版本以及 HTTPS 证书**
4. On a physical phone preview, enable **打开调试 (Enable Debug / vConsole)** in the Mini Program capsule menu to bypass domain checks during LAN testing. Disable debug mode and use a real HTTPS + `业务域名` origin before submitting for WeChat review.
