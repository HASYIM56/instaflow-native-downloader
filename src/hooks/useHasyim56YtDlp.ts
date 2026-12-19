import { useCallback, useEffect, useRef, useState } from 'react';
import type { PluginListenerHandle } from '@capacitor/core';
import {
  Hasyim56YtDlp,
  isHasyim56NativePlatform,
  type Hasyim56EngineInfo,
  type Hasyim56EnvironmentValidation,
  type Hasyim56JobEvent,
} from '../plugins/hasyim56YtDlp';

export function useHasyim56YtDlp(onJobEvent?: (event: Hasyim56JobEvent) => void) {
  const [nativeActive] = useState<boolean>(() => isHasyim56NativePlatform());
  const [engineInfo, setEngineInfo] = useState<Hasyim56EngineInfo | null>(null);
  const [envValidation, setEnvValidation] = useState<Hasyim56EnvironmentValidation | null>(null);
  const [latestEvent, setLatestEvent] = useState<Hasyim56JobEvent | null>(null);
  const [isValidating, setIsValidating] = useState(false);
  const [engineError, setEngineError] = useState<string | null>(null);
  const onJobEventRef = useRef(onJobEvent);
  onJobEventRef.current = onJobEvent;

  useEffect(() => {
    const handles: PluginListenerHandle[] = [];
    let disposed = false;

    const attach = async () => {
      const events = [
        'hasyim56_status',
        'hasyim56_progress',
        'hasyim56_stage',
        'hasyim56_result',
        'hasyim56_error',
      ] as const;

      for (const evt of events) {
        const handle = await Hasyim56YtDlp.addListener(evt, (payload) => {
          if (!disposed) {
            setLatestEvent(payload);
            onJobEventRef.current?.(payload);
          }
        });
        handles.push(handle);
      }

      if (nativeActive) {
        try {
          await Hasyim56YtDlp.initialize();
          const info = await Hasyim56YtDlp.getEngineInfo();
          if (!disposed) setEngineInfo(info);
        } catch (err) {
          if (!disposed) {
            setEngineError(err instanceof Error ? err.message : 'Engine initialization failed');
          }
        }
      }
    };

    void attach();

    return () => {
      disposed = true;
      for (const handle of handles) {
        void handle.remove();
      }
    };
  }, [nativeActive]);

  const runInitializeAndValidate = useCallback(async () => {
    setIsValidating(true);
    setEngineError(null);
    try {
      await Hasyim56YtDlp.initialize();
      const [info, env] = await Promise.all([
        Hasyim56YtDlp.getEngineInfo(),
        Hasyim56YtDlp.validateEnvironment(),
      ]);
      setEngineInfo(info);
      setEnvValidation(env);
    } catch (err) {
      setEngineError(err instanceof Error ? err.message : 'Validation failed');
    } finally {
      setIsValidating(false);
    }
  }, []);

  const pickSafFolder = useCallback(async () => {
    setEngineError(null);
    try {
      const res = await Hasyim56YtDlp.pickStorageDirectory();
      const env = await Hasyim56YtDlp.validateEnvironment();
      setEnvValidation(env);
      return res;
    } catch (err) {
      setEngineError(err instanceof Error ? err.message : 'Folder selection failed');
      return null;
    }
  }, []);

  const clearSafFolder = useCallback(async () => {
    setEngineError(null);
    try {
      await Hasyim56YtDlp.clearStorageDirectory();
      const env = await Hasyim56YtDlp.validateEnvironment();
      setEnvValidation(env);
    } catch (err) {
      setEngineError(err instanceof Error ? err.message : 'Failed to clear SAF folder');
    }
  }, []);

  return {
    nativeActive,
    engineInfo,
    envValidation,
    latestEvent,
    isValidating,
    engineError,
    runInitializeAndValidate,
    pickSafFolder,
    clearSafFolder,
  };
}
