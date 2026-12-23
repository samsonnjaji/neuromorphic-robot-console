// Serves the web app from Cloudflare and passes API calls, WebSockets included, to the NRC server.
export default {
  async fetch(request, env) {
    const url = new URL(request.url)
    if (url.protocol === 'http:') {
      url.protocol = 'https:'
      return Response.redirect(url, 308)
    }
    if (url.pathname !== '/api' && !url.pathname.startsWith('/api/')) return env.ASSETS.fetch(request)
    return fetch(new Request(new URL(url.pathname + url.search, env.NRC_SERVER), request), { redirect: 'manual' })
  },
}
