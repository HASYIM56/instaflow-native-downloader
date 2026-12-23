import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.instaflow.hasyim56',
  appName: 'InstaFlow',
  webDir: 'dist',
  android: {
    path: 'android-app',
    allowMixedContent: false,
    captureInput: true,
    webContentsDebuggingEnabled: false,
  },
  plugins: {
    Hasyim56YtDlp: {
      pluginSignature: 'hasyim56',
      embeddedMode: true,
    },
    Hasyim56Instaloader: {
      pluginSignature: 'hasyim56',
      embeddedMode: true,
    },
  },
};

export default config;
