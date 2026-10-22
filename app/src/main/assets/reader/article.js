"use strict";
// Runs inside the web page (tabs.executeScript) after Readability.js: returns the article.
// Readability works on a copy, so the page itself is not changed.
(() => {
  try {
    const readerable = typeof isProbablyReaderable === "function" ? isProbablyReaderable(document, { minContentLength: 100, minScore: 10 }) : true;
    const a = new Readability(document.cloneNode(true), { charThreshold: 300 }).parse();
    if (!a || !a.content) return null;
    return {
      readerable,
      title: a.title || document.title || "",
      byline: a.byline || "",
      siteName: a.siteName || location.hostname,
      lang: a.lang || document.documentElement.lang || "",
      dir: a.dir || "",
      excerpt: a.excerpt || "",
      published: a.publishedTime || "",
      length: a.length || 0,
      content: a.content,
      url: location.href,
    };
  } catch (e) {
    return null;
  }
})();
