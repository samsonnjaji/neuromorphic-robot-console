// Serves the web app from Cloudflare and passes API calls, WebSockets included, to the NRC server.
export default {
  async fetch(request, env) {
    const url = new URL(request.url)
    if (url.protocol === 'http:') {
      url.protocol = 'https:'
      return Response.redirect(url, 308)
    }
    if (url.pathname !== '/api' && !url.pathname.startsWith('/api/')) {
      const file = await env.ASSETS.fetch(request)
      if (file.status < 400) return file
      // _headers also marks a missing .wasm as valid for a year. During an update a browser would keep that answer.
      const missing = new Response(file.body, file)
      missing.headers.set('Cache-Control', 'no-store')
      return missing
    }
    return fetch(new Request(new URL(url.pathname + url.search, env.NRC_SERVER), request), { redirect: 'manual' })
  },
}
