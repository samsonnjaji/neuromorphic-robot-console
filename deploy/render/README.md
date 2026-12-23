# Run an NRC server for free

[Render](https://render.com) runs the server and [Supabase](https://supabase.com) holds the PostgreSQL database. Both have free plans, with these limits:

- Render's free server sleeps after 15 minutes without visitors. The next visit has to wait 1 to 2 minutes. It stays awake while a robot sends telemetry.
- Supabase pauses a free project after about a week with too little activity. Resume it in its dashboard; until then the NRC server cannot start.
- There is no object storage, so recordings from the edge gateway cannot be uploaded.

## 1. Database

1. Create a Supabase project in the region nearest to the server, and keep the database password.
2. Turn the **Data API** off for the project. NRC does not use it, and it could expose the tables to the internet.
3. Choose **Connect** and note the host and user of the **Session pooler**. The direct connection needs IPv6, which Render does not offer.

## 2. Server

In Render choose **New**, **Blueprint** and this repository, or your fork. It reads [`render.yaml`](../../render.yaml) and asks for:

| Variable | Value |
| --- | --- |
| `NRC_API_TOKEN` | 24 to 256 random characters from letters, digits, `.`, `_`, `~` and `-` |
| `NRC_DATABASE_URL` | `jdbc:postgresql://<pooler host>:5432/postgres?sslmode=require` |
| `NRC_DATABASE_USER` | `postgres.<project reference>` |
| `NRC_DATABASE_PASSWORD` | The database password |

Then enter the server's `https://` address and the token in the app's Settings.

## 3. Web app on Cloudflare (optional)

Cloudflare can serve the web app and pass API calls to the server. The page then opens at once even while the server is asleep, and your own domain does not use up one of Render's.

1. Unpack `platform-api-<version>.zip` from the [release](https://github.com/samsonnjaji/neuromorphic-robot-console/releases) and copy its `web` folder to `deploy/cloudflare/web`. Delete the `.map` file and copy `deploy/cloudflare/_headers` into the folder.
2. In [`wrangler.jsonc`](../cloudflare/wrangler.jsonc), set `NRC_SERVER` to the address that Render shows for your server.
3. Run `npx wrangler deploy` in `deploy/cloudflare`.
4. Add your domain to the worker under **Settings**, **Domains & Routes**.

Without Cloudflare, add the domain under the Render service's **Settings**, **Custom Domains**.

## Update

Change `NRC_VERSION` in the [`Dockerfile`](Dockerfile) to a published release and deploy again. If you use Cloudflare, repeat step 3 with the new release.
