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

## 3. Your own domain

Add it under the service's **Settings**, **Custom Domains**, and create the DNS record that Render shows.

## Update

Change `NRC_VERSION` in the [`Dockerfile`](Dockerfile) to a published release and deploy again.
