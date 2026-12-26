<!-- Generated from https://api.vocalstack.com/docs/guides/connect-an-app.md; edits here are overwritten. -->

# Connect an app with one click

> Let the people who use your app connect their VocalStack account with one Authenticate click — OAuth 2.0 authorization code with PKCE, where the access token is an API key — instead of pasting a key.

| Endpoint | What it does |
|---|---|
| `POST /v1/connect/token` | Redeem a connect code |
| `GET /v1/me` | Get the current account |

If your app runs on your users' own servers (a CMS plugin, a self-hosted tool), each of them needs an API key for their own VocalStack account. One-click Connect gets it for them: your app opens VocalStack's dashboard, the person signs in and clicks **Authenticate**, and your server receives a key named after your app. Nobody copies a key, and the key never passes through a browser.

It is OAuth 2.0's authorization code flow with PKCE (RFC 7636, `S256` only), and the access token it issues is an ordinary API key. There is nothing to register: the consent screen shows the person the host of your `redirect_uri`, so they can tell whose server will hold the key.

1. You → VocalStack: `open {dashboard}/connect?response_type=code&client_name=…&redirect_uri=…&state=…&code_challenge=…&code_challenge_method=S256&scope=read write` (in a new tab)
2. VocalStack → you: `the consent screen: sign in, pick the workspace, Authenticate` (owners and admins only)
3. VocalStack → you: `redirect_uri?code=…&state=…` (or ?error=access_denied&state=… on Cancel)
4. You → VocalStack: `POST /v1/connect/token  grant_type=authorization_code, code, code_verifier, redirect_uri` (from your server)
5. VocalStack → you: `{ access_token: "vs_key_…", token_type: "api_key", key_id, scope, reach, account: { name }, workspace: { id, name, personal, iconUrl } }`

## 1. Send the person to the consent screen

Make a random `state` and a PKCE verifier (43 to 128 characters of `A-Z a-z 0-9 - . _ ~`; 32 or more random bytes, base64url-encoded, are right), keep both on your server for a few minutes, and open the dashboard's `/connect` page with:

| Parameter | Value |
|---|---|
| `response_type` | `code` |
| `client_name` | Your app as the person will recognise it, at most 100 characters: `drbc.org (Payload CMS)`. The key is named after it. |
| `redirect_uri` | Where the dashboard sends the browser back to: absolute `https`, or `http` for `localhost` / `127.0.0.1` while you develop. No fragment. |
| `state` | Your random value; it comes back unchanged. |
| `code_challenge` | `BASE64URL(SHA256(verifier))`, without padding (43 characters). |
| `code_challenge_method` | `S256` |
| `scope` | `read`, `write` or `read write`. `write` is enough to transcribe files and links and to open realtime sessions. An app on the person's computer (a `localhost` / `127.0.0.1` redirect) may add `recordings:publish`, with `write`, to start and stop live transcriptions. Keys with full access, or a web app's key with `recordings:publish`, are made by hand in the dashboard. |
| `reach` | Optional. `own` (the default with `write`): the key reaches only what your app creates with it, its transcriptions and broadcasts and everything in them; the account's other ones answer `404`. `account`: everything on the account, whoever made it (the default, and the only reach, without `write`). |
| `workspace` | Optional. The `id` of the workspace your app is connected to now (`workspace.id` from the token answer or `GET /v1/me`): the consent screen starts on it when the person connects again to change workspace. Anything else is ignored, and the person can still pick another. |

A link that breaks a rule gets an error page and never redirects, so check it while you build.

## 2. The person authenticates

The dashboard asks the person to sign in if they are not, then shows your `redirect_uri`'s host (and whether it is https or a site on their own computer), the name you sent (marked as not checked), the account the key will act for — they choose when they belong to several — what the scopes allow and what the key reaches. Only owners and admins of an organization can connect an app to it.

**Authenticate** sends the browser to `redirect_uri?code=…&state=…`. **Cancel** sends it to `redirect_uri?error=access_denied&state=…`. Either way, check `state` against the one you kept before you do anything else.

## 3. Redeem the code on your server

Within two minutes, post the code with the verifier and the same `redirect_uri` to `POST /v1/connect/token`, form-encoded, from your server. No API key is needed: the code and its verifier are the proof. The answer carries the key (`access_token`), its id, the granted `scope`, its `reach` and the `workspace` the person picked (its `id`, `name`, whether it is their `personal` one, and `iconUrl`); store the key as you would one your user pasted. It is shown once, in this answer.

A code works once. A second redemption, a wrong verifier, a different `redirect_uri` or an expired code answers `400` with `{"error": "invalid_grant", "error_description": "…"}` (and spends the code; a second redemption with the right verifier and `redirect_uri` also revokes the key the first one issued); a missing or repeated parameter is `invalid_request`, any `grant_type` but `authorization_code` is `unsupported_grant_type`. A request from a web page is refused: keys are for servers.

A standard OAuth 2.0 client (an automation platform's built-in OAuth 2 sign-in, an OAuth library) works as it is: give it `https://app.vocalstack.com/connect` as the authorization URL and `https://api.vocalstack.com/v1/connect/token` as the token URL, with PKCE (`S256`), any client ID, no secret and the scope `read write`, and add `client_name` (and `reach` if you want it) to the authorization URL's parameters. Because it sends its `client_id` (or HTTP Basic client authentication), the answer's `token_type` is `Bearer`, so the client sends the key as `Authorization: Bearer`. The answer has no `expires_in` or `refresh_token`: the key lasts until it is revoked.

## 4. Afterwards

The key is listed in Developers → API keys under your `client_name`, marked as a connected app, where the person can revoke it. Use it like any key: `GET /v1/me` says who it is and names its `workspace` again, so a rename or a new icon reaches your app. A key belongs to one workspace: everything it makes lands there and is billed there, and to work in another workspace the person connects again and picks it. `workspace.iconUrl` is the workspace's own icon (a PNG), a link relative to the API's address that needs no key; it is null when the workspace has none. Connecting again makes a new key and revokes the one the same person got earlier for the same app (the same `client_name` and `redirect_uri`) and workspace, so your app holds one key per person and workspace. When the person signs out of your app or switches workspace, revoke the key it holds with `POST /v1/connect/revoke`, sent with that key and no body: it answers `204` and the key stops working at once. An app that streams to the account over RTMP makes a stream key of its own with `POST /v1/rtmp/keys`; it works while the app's key does, so revoking the app stops its stream too.

## Complete code

Each program runs as it is once `VOCALSTACK_API_KEY` holds one of your API keys.

### `ConnectApp.java`

```java
import com.vocalstack.VocalStack;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class ConnectApp {
    static final String DASHBOARD = System.getenv().getOrDefault("VOCALSTACK_DASHBOARD_URL", "https://app.vocalstack.com");
    static final String REDIRECT_URI = "https://example.com/api/vocalstack/callback";
    // One sign-in in flight; keep these in your session store instead.
    static final Map<String, String> PENDING = new ConcurrentHashMap<>();
    static final SecureRandom RANDOM = new SecureRandom();

    static String base64url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String randomBase64url(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return base64url(b);
    }

    public static String connectUrl() throws NoSuchAlgorithmException {
        String state = randomBase64url(24);
        String verifier = randomBase64url(48);
        PENDING.put(state, verifier);
        Map<String, String> q = new LinkedHashMap<>();
        q.put("response_type", "code");
        q.put("client_name", "example.com (My CMS)");
        q.put("redirect_uri", REDIRECT_URI);
        q.put("state", state);
        q.put("code_challenge", base64url(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))));
        q.put("code_challenge_method", "S256");
        q.put("scope", "read write");
        return DASHBOARD + "/connect?" + q.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    public static String callback(Map<String, String> query) {
        String verifier = PENDING.remove(query.getOrDefault("state", ""));
        if (verifier == null) {
            throw new IllegalStateException("unknown or reused state");
        }
        if (query.containsKey("error")) {
            throw new IllegalStateException("not connected: " + query.get("error"));
        }

        Map<String, Object> token;
        try (VocalStack vs = VocalStack.builder().baseUrl("https://api.vocalstack.com").build()) {
            token = vs.connect().token(query.getOrDefault("code", ""), verifier, REDIRECT_URI);
        }
        Map<?, ?> workspace = (Map<?, ?>) token.get("workspace");
        System.out.println("connected to " + workspace.get("name") + " (" + token.get("scope") + ")");

        String key = (String) token.get("access_token");
        try (VocalStack vs = VocalStack.builder().baseUrl("https://api.vocalstack.com").apiKey(key).build()) {
            Map<String, Object> me = vs.me().get();
            System.out.println(Objects.equals(me.get("apiKeyId"), token.get("key_id")));
        }
        return key;
    }
}
```

---

The same guide for every SDK and for plain HTTP + WebSocket: https://api.vocalstack.com/docs/guides/connect-an-app.md. Every guide: [docs/](./).
