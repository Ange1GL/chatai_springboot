export const environment = {
  production: false,
  // Empty on purpose: the panel and the API share one origin, so the XSRF-TOKEN cookie is readable by the page.
  // `ng serve` forwards /api/* to the backend (proxy.conf.json) and removes the /api prefix.
  apiBaseUrl: '',
};
