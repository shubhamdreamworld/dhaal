// Dhaal's page for a load that failed (BrowserViewModel.onLoadError). Everything shown comes from
// the query string and is set as text, never as HTML, so a hostile address can't inject anything.
// "Try again" only ever opens an http(s) address. There is deliberately no "continue anyway" for
// certificate errors: a bad certificate is never bypassed.
(function () {
  // Gecko shows an error page under the address that failed (location is that address), so the
  // details are read from the error page's own address.
  const own = (() => { try { return new URL(document.documentURI).search } catch (e) { return '' } })()
  const q = new URLSearchParams(own || location.search)
  const kind = q.get('kind') || 'unknown'
  const url = q.get('url') || ''
  const code = q.get('code') || ''
  const host = (() => { try { return new URL(url).hostname } catch (e) { return '' } })()
  const site = host || 'this site'
  const T = {
    host: ['🔎', "Can't find this site", `Dhaal couldn't find ${site}. Check the address for typos. If it is right, the site may be down or no longer exist.`, true],
    offline: ['📡', "You're offline", 'The phone has no internet connection. Connect to Wi-Fi or mobile data, then try again.', true],
    refused: ['🚫', 'The site refused to connect', `${site} didn't accept the connection. It may be down, or busy. Try again in a moment.`, true],
    timeout: ['⏳', 'The site took too long', `${site} didn't answer in time. The connection may be slow. Try again.`, true],
    reset: ['🔌', 'The connection broke', `The connection to ${site} was interrupted while loading. Try again.`, true],
    vpn: ['🛡️', 'Private VPN is connecting', 'Pages wait until Tor is connected, so nothing leaves the phone outside it. This page opens by itself when the VPN is ready.', true],
    proxy: ['🛡️', "Couldn't reach the private VPN", "Dhaal's Tor VPN isn't answering. Open the VPN panel and connect again, or switch it off to browse without it.", true],
    cert: ['🔒', 'This connection is not safe', `${site} sent a certificate Dhaal can't trust (wrong site, expired, or self-made). Someone could be reading or changing what you send, so the page was not opened. Don't sign in or enter details here.`, false],
    tls: ['🔒', "Couldn't connect securely", `A secure connection to ${site} couldn't be made. The site's security settings may be out of date. The page was not opened.`, true],
    httpsonly: ['🔒', 'No secure version of this site', `${site} doesn't offer a secure (HTTPS) connection, and Dhaal opens secure pages only. You can allow insecure sites in Settings → Privacy.`, false],
    unsafe: ['⛔', 'Deceptive or harmful site', `${site} is reported as unsafe (phishing or malware). The page was not opened.`, false],
    redirect: ['🔁', 'This page keeps redirecting', `${site} sends the browser round in a loop. Clearing this site's cookies often fixes it.`, true],
    crash: ['💥', 'This page keeps crashing', `${site} stopped working twice in a row, so Dhaal didn't open it again by itself.`, true],
    cut: ['📄', "The PDF didn't arrive completely", `The connection to ${site} broke before the whole file was here. Try again.`, true],
    content: ['📄', "This page can't be shown", `${site} sent something Dhaal can't display (damaged or an unsupported type).`, true],
    address: ['❓', "That address doesn't work", "It isn't a web address Dhaal can open. Check it, or type words to search instead.", false],
    unknown: ['⚠️', "This page didn't load", `Something went wrong while opening ${site}. Try again.`, true],
  }
  const [icon, title, text, retry] = T[kind] || T.unknown
  document.getElementById('icon').textContent = icon
  document.getElementById('title').textContent = title
  document.title = title
  document.getElementById('text').textContent = text
  document.getElementById('url').textContent = url
  if (code && code !== '0') document.getElementById('code').textContent = 'Error ' + code
  const b = document.getElementById('retry')
  if (retry && /^https?:\/\//i.test(url)) {
    b.hidden = false
    b.onclick = () => { location.href = url }
  }
})()
