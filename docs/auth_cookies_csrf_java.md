# Access and refresh tokens in cookies, with CSRF (backend_java)

For a browser client (the future admin panel). Postman, curl, mobile apps and other services keep working with the
`Authorization: Bearer` header.

## The model

| | Access token | Refresh token | CSRF token |
|---|---|---|---|
| What | signed JWT, 15 min | opaque random value, 7 days, rotated at every use | random value |
| Cookie | `access_token`, **HttpOnly**, path `/` | `refresh_token`, **HttpOnly**, path `/auth` | `XSRF-TOKEN`, readable by JavaScript, path `/` |
| Why that path | every API route needs it | only refresh, logout and change-password ever need it; the rest of the API never receives it | the page copies it into a header |
| In the JSON body | no (only with `tokens-in-body`, dev) | no (only with `tokens-in-body`, dev) | no |

- **HttpOnly** means JavaScript cannot read the two tokens, so an XSS bug cannot steal them.
- **CSRF** is the opposite risk: the browser attaches cookies by itself, so another site can make the browser send a request with
  them. Protection by **double submit**: every POST/PUT/PATCH/DELETE must carry the `XSRF-TOKEN` cookie's value in the `X-XSRF-TOKEN`
  header. The other site can make the browser send the cookie but cannot read it, so it cannot fill in the header.
- **SameSite** (Lax by default; Strict if the panel and the API share a site; None only for a different site, and then Secure is a must) is the second layer.

## What the client does

1. At start: `GET /auth/csrf` (204). The response sets the `XSRF-TOKEN` cookie.
2. For every POST/PUT/PATCH/DELETE: header `X-XSRF-TOKEN: <value of the XSRF-TOKEN cookie>`, and `credentials: 'include'` (fetch) / `withCredentials` (XHR).
3. `POST /auth/login` (with the header). The response sets `access_token` and `refresh_token`; the body has the user and `expiresIn`, no tokens.
4. When a call answers 401: `POST /auth/refresh` (with the header, no body). It rotates both cookies. If it answers 401 too, the cookies are
   deleted for you: show the login page.
5. `POST /auth/logout` (with the header). Needs only the refresh cookie (the access token may be the very thing that expired). Always 204,
   always deletes both cookies, revokes the whole login when the token is known.

A CSRF failure is `403` with `"code": "CSRF_INVALID"`: fetch `/auth/csrf` again and retry once.

## The two profiles

| Run | Command | CSRF | Cookies `Secure` | Tokens in the body |
|---|---|---|---|---|
| **Without CSRF** (default, Postman) | `./mvnw spring-boot:run` (profile `dev`) | off | no (plain HTTP) | yes |
| **With CSRF** locally | the same command, with `APP_CSRF_ENABLED=true` and `APP_TOKENS_IN_BODY=false` in `backend_java/.env` | on | no (plain HTTP) | no |
| **Production** | `SPRING_PROFILES_ACTIVE=prod` | on | yes | no |

There are only three config files: `application.yaml` (base), `application-dev.yaml` (the "without" mode; its CSRF and body-token settings read
`APP_CSRF_ENABLED` and `APP_TOKENS_IN_BODY`, defaulting to off and on) and `application-prod.yaml` ("with" plus Secure, fixed on).
The defaults in `WebSecurityProperties` are the safe ones (CSRF on, Secure, nothing in the body): a file that sets nothing is protected.
Never run `dev` outside a developer's machine. Both modes were run from the built jar and exercised with curl.

Settings (`app.web-security.*`): `csrf.enabled`, `tokens-in-body`, `cookie.secure`, `cookie.same-site`, `cookie.access-name`, `cookie.refresh-name`,
`cookie.access-path`, `cookie.refresh-path`, `cors-allowed-origins` (exact origins, no `*`; empty means no CORS). In prod: `COOKIE_SAME_SITE`, `HOST_CORS`.

## What is and is not checked by CSRF

- **Checked:** every unsafe request that relies on a cookie, including login, refresh and logout.
- **Not checked:** requests with their own `Authorization: Bearer` header (a header cannot be attached from another site, so there is nothing to forge;
  Spring's resource server skips CSRF for them by design), and Meta's webhook (no cookies; it proves itself with its HMAC signature).
- GET/HEAD/OPTIONS are never checked (they must not change anything).

## Traps found while building this (and tests that guard them)

1. **A token resolver that reads the cookie switches CSRF off.** Spring's resource server ignores CSRF for any request it can resolve a bearer
   token from. If the cookie is read by the resolver, every cookie request looks like a header request and CSRF is never checked. The cookie is
   turned into a header by `CookieAuthenticationFilter` AFTER the CSRF filter. (`CookieCsrfAuthTest`)
2. **Spring's default CSRF handler expects a masked token** that no client can produce from the raw cookie, so every POST would be refused.
   `SpaCsrfTokenRequestHandler` compares the raw value. The cookie is only written if something asks for the token's value on a JSON API:
   `CsrfCookieFilter` does.
3. **A refresh cookie with path `/auth/refresh` never reaches logout** (browsers send a cookie only to matching paths), so logout could not revoke
   anything. The reference project has this; here the path is `/auth`.
4. **A stale access cookie must not block login.** The cookie is not read on login, refresh, logout and csrf. (`CookieCsrfAuthTest`)
5. **The `SameSite` attribute does not show in MockMvc**: it is checked against a real Tomcat. (`CookieAttributesOverHttpTest`)

## Differences from the reference project (`bookingai_app`)

Same idea (HttpOnly cookies, `XSRF-TOKEN` + `X-XSRF-TOKEN`, a `GET /auth/csrf`, one profile without CSRF and one with), with these changes:
the CSRF flag defaults to ON (fail-safe) and lives with the cookie settings; tokens can also come in the body for Postman in `dev`; logout works
from the refresh token alone; refresh cookie path `/auth`; Bearer-header requests skip CSRF; `Secure` and `SameSite` are applied to the XSRF cookie too;
CORS with credentials is opt-in with exact origins, and a `None`-without-Secure or wildcard setting stops the app at startup.

## Not done

- No web panel exists yet, so nothing was tried in a real browser (only MockMvc, a real Tomcat and curl).
- The refresh cookie's lifetime is the 7 days of the token (no sliding session beyond rotation: each refresh issues a new 7-day token).
- Cross-site deployments (panel and API on different sites) need `SameSite=None`, HTTPS and `HOST_CORS`; not tested end to end.
