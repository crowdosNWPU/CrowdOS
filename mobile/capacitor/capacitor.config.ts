import type { CapacitorConfig } from '@capacitor/cli'

/**
 * CrowdOS Worker Capacitor 6 Configuration
 *
 * Two deployment modes are supported:
 *
 * 1. Live Server Mode (recommended for field deployments with dynamic APIs & SSE):
 *    Set `CROWDOS_SERVER_URL`, e.g.:
 *      CROWDOS_SERVER_URL="https://crowdos.example.com/worker" npx cap sync
 *    For local LAN HTTP testing only (non-production):
 *      CROWDOS_SERVER_URL="http://192.168.1.100:8080/worker" CROWDOS_ALLOW_CLEARTEXT="true" npx cap sync
 *
 * 2. Bundled Static Web Mode (offline-first shell):
 *    Leave `CROWDOS_SERVER_URL` unset and run `npm run sync:web` (or `sync:web:win`)
 *    to copy the compiled `crowdos-web/dist` assets into `mobile/capacitor/www`.
 */
const serverUrl = process.env.CROWDOS_SERVER_URL?.trim()
const allowCleartext = process.env.CROWDOS_ALLOW_CLEARTEXT === 'true'

const config: CapacitorConfig = {
  appId: 'cn.crowdos.worker',
  appName: 'CrowdOS Worker',
  webDir: 'www',
  server: serverUrl
    ? {
        url: serverUrl,
        // NOTE: Enable cleartext ONLY for trusted LAN HTTP debugging.
        // Production Android/iOS deployments MUST serve CrowdOS over HTTPS
        // so browser Camera, Geolocation, and Audio APIs operate in a secure context.
        cleartext: allowCleartext
      }
    : {
        // Serves bundled static assets over https://localhost on Android so
        // Web Geolocation, Camera, and IndexedDB offline queues work cleanly.
        androidScheme: 'https',
        // Uncomment below ONLY when pointing bundled API calls to a plain-HTTP LAN server:
        // cleartext: true
      },
  android: {
    allowMixedContent: allowCleartext
  },
  ios: {
    contentInset: 'automatic'
  }
}

export default config
