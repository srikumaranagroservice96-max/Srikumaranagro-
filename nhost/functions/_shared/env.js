/**
 * Runtime-safe environment variable reader for backend API server (Node.js 18+/22)
 * with explicit override map support for local automated tests.
 */
export function readEnv(key, fallback = '') {
  const overrideEnv = globalThis.__SKAS_ENV__;
  if (overrideEnv && Object.prototype.hasOwnProperty.call(overrideEnv, key)) {
    const val = overrideEnv[key];
    if (val !== undefined && val !== null) return String(val);
  }
  const nodeEnv = globalThis.process?.env;
  if (nodeEnv && Object.prototype.hasOwnProperty.call(nodeEnv, key)) {
    const val = nodeEnv[key];
    if (val !== undefined && val !== null) return String(val);
  }
  return fallback;
}

export function getEnvObject() {
  return {
    ...(globalThis.process?.env || {}),
    ...(globalThis.__SKAS_ENV__ || {}),
  };
}

export function isProductionEnv() {
  const mode = readEnv('ENVIRONMENT', readEnv('NODE_ENV', 'production')).trim().toLowerCase();
  return mode !== 'development' && mode !== 'test';
}
