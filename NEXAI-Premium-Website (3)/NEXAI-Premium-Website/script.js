
"use strict";

// NEXAI landing page
const TRACKER_URL =
  "https://nexai-download-tracker.comage.workers.dev";

// Footer year
const yearElement = document.getElementById("year");

if (yearElement) {
  yearElement.textContent = new Date().getFullYear();
}

// Create an anonymous visitor ID.
// This does not collect names, email addresses or precise location.
function getVisitorId() {
  const storageKey = "nexai_visitor_id";

  try {
    let visitorId = localStorage.getItem(storageKey);

    if (!visitorId) {
      visitorId = crypto.randomUUID();
      localStorage.setItem(storageKey, visitorId);
    }

    return visitorId;
  } catch {
    return crypto.randomUUID();
  }
}

const visitorId = getVisitorId();

// Send website activity to Cloudflare Worker
function trackEvent(eventType) {
  fetch(`${TRACKER_URL}/api/track`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json"
    },
    body: JSON.stringify({
      visitor_id: visitorId,
      event_type: eventType,
      page: window.location.pathname
    }),
    keepalive: true
  }).catch((error) => {
    console.warn("NEXAI tracking unavailable:", error);
  });
}

// Record page visit
trackEvent("page_view");

// Record activity every minute while page is visible
setInterval(() => {
  if (!document.hidden) {
    trackEvent("heartbeat");
  }
}, 60000);
