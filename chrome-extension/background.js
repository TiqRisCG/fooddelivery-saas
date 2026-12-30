chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  if (message.type !== "SEND_ORDER") {
    return false;
  }

  const { apiUrl, integrationKey, idempotencyKey, payload } = message;
  const companyId = message.companyId || payload?.companyId || payload?.company_id;
  const restaurantId = message.restaurantId || payload?.restaurantId || payload?.restaurant_id;

  fetch(`${apiUrl}/api/integrations/orders`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-Integration-Key": integrationKey,
      "Idempotency-Key": idempotencyKey
    },
    body: JSON.stringify(payload)
  })
    .then(async (res) => {
      const text = await res.text();
      if (!res.ok) {
        sendResponse({ ok: false, status: res.status, error: text || res.statusText });
        return;
      }

      const data = text ? JSON.parse(text) : {};
      let evaluation = null;

      if (companyId && restaurantId) {
        try {
          const evalUrl =
            `${apiUrl}/api/dispatch/evaluate` +
            `?companyId=${encodeURIComponent(companyId)}` +
            `&restaurantId=${encodeURIComponent(restaurantId)}`;
          const evalRes = await fetch(evalUrl, { method: "POST" });
          evaluation = evalRes.ok ? await evalRes.json() : { ok: false, status: evalRes.status };
        } catch (evalErr) {
          evaluation = { ok: false, error: String(evalErr) };
        }
      }

      sendResponse({ ok: true, status: res.status, data, evaluation });
    })
    .catch((err) => {
      sendResponse({ ok: false, status: 0, error: String(err) });
    });

  return true;
});