const ACCESS_TOKEN_KEY = 'hirelens_access_token';

export const UNAUTHORIZED_EVENT = 'hirelens:unauthorized';

function getStorage() {
  if (typeof window === 'undefined') {
    return null;
  }
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}

export function getAccessToken() {
  return getStorage()?.getItem(ACCESS_TOKEN_KEY) || null;
}

export function setAccessToken(token) {
  const storage = getStorage();
  if (!storage) return;
  if (token) {
    storage.setItem(ACCESS_TOKEN_KEY, token);
  } else {
    storage.removeItem(ACCESS_TOKEN_KEY);
  }
}

export function clearAccessToken() {
  getStorage()?.removeItem(ACCESS_TOKEN_KEY);
}

export function notifyUnauthorized() {
  clearAccessToken();
  if (typeof window !== 'undefined' && typeof window.dispatchEvent === 'function') {
    window.dispatchEvent(new CustomEvent(UNAUTHORIZED_EVENT));
  }
}
