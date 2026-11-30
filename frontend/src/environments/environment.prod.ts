export const environment = {
  production: true,
  // Empty on purpose: Caddy serves the panel and forwards /api/* to the backend (removing the prefix) on the same origin.
  apiBaseUrl: '',
};
