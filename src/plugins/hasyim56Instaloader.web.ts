import { WebPlugin } from '@capacitor/core';
import type {
  Hasyim56InstaloaderPlugin,
  InstaloaderDownloadJob,
  InstaloaderDownloadOptions,
  InstaloaderMetadata,
  InstaloaderStatus,
} from './hasyim56Instaloader';

export class Hasyim56InstaloaderWeb extends WebPlugin implements Hasyim56InstaloaderPlugin {
  async getEngineInfo(): Promise<InstaloaderStatus> {
    const resp = await fetch('/api/v1/instaloader/status');
    if (!resp.ok) {
      throw new Error(`Unable to check Instaloader status (${resp.status})`);
    }
    return (await resp.json()) as InstaloaderStatus;
  }

  async validateEnvironment(): Promise<InstaloaderStatus> {
    return this.getEngineInfo();
  }

  async inspectImages(options: { url: string; maxItems?: number }): Promise<InstaloaderMetadata> {
    const resp = await fetch('/api/v1/instaloader/inspect', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: options.url, maxItems: options.maxItems }),
    });
    const payload = (await resp.json().catch(() => null)) as
      | (InstaloaderMetadata & { message?: string; code?: string })
      | null;
    if (!resp.ok || !payload) {
      throw new Error(payload?.message || `Instaloader inspection failed (${resp.status})`);
    }
    return payload;
  }

  async downloadImages(options: {
    url: string;
    jobId?: string;
    options?: Omit<InstaloaderDownloadOptions, 'url'>;
  }): Promise<Record<string, unknown>> {
    const job = await startInstaloaderWebJob({
      url: options.url,
      ...(options.options || {}),
    });
    return job as unknown as Record<string, unknown>;
  }

  async cancelDownload(options: { jobId: string }): Promise<{ ok: boolean; cancelled: boolean }> {
    const resp = await fetch(
      `/api/v1/instaloader/downloads/${encodeURIComponent(options.jobId)}/cancel`,
      { method: 'POST' }
    );
    return { ok: resp.ok, cancelled: resp.ok };
  }
}

export async function fetchInstaloaderStatus(): Promise<InstaloaderStatus> {
  const resp = await fetch('/api/v1/instaloader/status');
  if (!resp.ok) {
    throw new Error(`Unable to reach Instaloader status endpoint (${resp.status})`);
  }
  return (await resp.json()) as InstaloaderStatus;
}

export async function inspectInstaloaderImages(url: string): Promise<InstaloaderMetadata> {
  const resp = await fetch('/api/v1/instaloader/inspect', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ url }),
  });
  const data = (await resp.json().catch(() => null)) as
    | (InstaloaderMetadata & { message?: string })
    | null;
  if (!resp.ok || !data) {
    throw new Error(data?.message || `Instaloader inspection failed (${resp.status})`);
  }
  return data;
}

export async function startInstaloaderWebJob(
  payload: InstaloaderDownloadOptions
): Promise<InstaloaderDownloadJob> {
  const resp = await fetch('/api/v1/instaloader/downloads', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  const data = (await resp.json().catch(() => null)) as
    | (InstaloaderDownloadJob & { message?: string })
    | null;
  if (!resp.ok || !data) {
    throw new Error(data?.message || `Failed to start image download (${resp.status})`);
  }
  return data;
}

export async function fetchInstaloaderJob(jobId: string): Promise<InstaloaderDownloadJob> {
  const resp = await fetch(`/api/v1/instaloader/downloads/${encodeURIComponent(jobId)}`);
  if (!resp.ok) {
    throw new Error(`Unable to fetch job (${resp.status})`);
  }
  return (await resp.json()) as InstaloaderDownloadJob;
}

export async function cancelInstaloaderJob(jobId: string): Promise<InstaloaderDownloadJob> {
  const resp = await fetch(`/api/v1/instaloader/downloads/${encodeURIComponent(jobId)}/cancel`, {
    method: 'POST',
  });
  const data = (await resp.json().catch(() => null)) as
    | (InstaloaderDownloadJob & { message?: string })
    | null;
  if (!resp.ok || !data) {
    throw new Error(data?.message || `Failed to cancel image download (${resp.status})`);
  }
  return data;
}

export async function retryInstaloaderJob(jobId: string): Promise<InstaloaderDownloadJob> {
  const resp = await fetch(`/api/v1/instaloader/downloads/${encodeURIComponent(jobId)}/retry`, {
    method: 'POST',
  });
  const data = (await resp.json().catch(() => null)) as
    | (InstaloaderDownloadJob & { message?: string })
    | null;
  if (!resp.ok || !data) {
    throw new Error(data?.message || `Failed to retry image download (${resp.status})`);
  }
  return data;
}
