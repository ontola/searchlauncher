// The shared native matcher stays authoritative, but asking it costs a round trip through the
// app's main thread. A request may not start before its answer arrives, so a page whose scripts
// load more scripts paid that wait at every step, and more so while the app was busy drawing.
// Answers are therefore remembered per page site and request host: after the first request to a
// host, a page's requests go ahead at once. The app clears the answers through the port whenever
// the filter list or a setting changes; without a connected port nothing is remembered.
const answers = new Map();
const pending = new Map();
const MAX_ANSWERS = 5000;
let port = null;
let generation = 0;

function connect() {
  let connected;
  try {
    connected = browser.runtime.connectNative("ad_blocking");
  } catch (_) {
    setTimeout(connect, 1000);
    return;
  }
  port = connected;
  connected.onMessage.addListener(message => {
    if (message && message.reset) forget();
  });
  connected.onDisconnect.addListener(() => {
    if (port === connected) port = null;
    forget();
    // The app sets its delegate only once this extension is installed, so the first try can fail.
    setTimeout(connect, 1000);
  });
}

function forget() {
  generation++;
  answers.clear();
  pending.clear();
}

function host(url) {
  try {
    return new URL(url).hostname;
  } catch (_) {
    return "";
  }
}

function origin(url) {
  try {
    return new URL(url).origin;
  } catch (_) {
    return "";
  }
}

// The page whose settings apply is the top-level document, also for requests made by its frames.
function pageUrlOf(details) {
  const ancestors = details.frameAncestors;
  if (ancestors && ancestors.length) return ancestors[ancestors.length - 1].url;
  if (details.type === "sub_frame") return details.originUrl || details.documentUrl || "";
  return details.documentUrl || details.originUrl || "";
}

async function ask(url, pageUrl) {
  let timer;
  try {
    const blocked = await Promise.race([
      browser.runtime.sendNativeMessage("ad_blocking", { url, pageUrl }),
      new Promise(resolve => { timer = setTimeout(() => resolve(null), 1000); })
    ]);
    return blocked === null ? null : blocked === true;
  } catch (_) {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

browser.webRequest.onBeforeRequest.addListener(details => {
  // Match the existing browser: never block a deliberate top-level navigation.
  if (details.type === "main_frame") return;
  let pageUrl = pageUrlOf(details);
  const requestHost = host(details.url);
  if (!pageUrl && details.tabId >= 0) {
    // No document to go by (rare): ask with the tab's address, as before, and remember nothing.
    return browser.tabs.get(details.tabId)
      .then(tab => ask(details.url, tab.url || ""))
      .then(blocked => ({ cancel: blocked === true }), () => ({}));
  }
  const key = origin(pageUrl) + " " + requestHost;
  const known = answers.get(key);
  if (known === true) return { cancel: true };
  if (known === false) return;
  let answer = pending.get(key);
  if (!answer) {
    const asked = generation;
    answer = ask(details.url, pageUrl).then(blocked => {
      if (asked === generation) {
        pending.delete(key);
        // A timeout or failure is not an answer: the next request asks again.
        if (port && blocked !== null) {
          if (answers.size >= MAX_ANSWERS) answers.clear();
          answers.set(key, blocked);
        }
      }
      return blocked === true;
    });
    pending.set(key, answer);
  }
  return answer.then(blocked => ({ cancel: blocked }));
}, { urls: ["http://*/*", "https://*/*"] }, ["blocking"]);

connect();
