const els = {
  apiUrl: document.getElementById("apiUrl"),
  restaurantId: document.getElementById("restaurantId"),
  integrationKey: document.getElementById("integrationKey"),
  platform: document.getElementById("platform"),
  externalOrderId: document.getElementById("externalOrderId"),
  fullAddress: document.getElementById("fullAddress"),
  subtotalAmount: document.getElementById("subtotalAmount"),
  saveBtn: document.getElementById("saveBtn"),
  sendBtn: document.getElementById("sendBtn"),
  output: document.getElementById("output")
};

function log(msg) {
  els.output.textContent = typeof msg === "string" ? msg : JSON.stringify(msg, null, 2);
}

chrome.storage.local.get(["apiUrl", "restaurantId", "integrationKey"], (data) => {
  if (data.apiUrl) els.apiUrl.value = data.apiUrl;
  if (data.restaurantId) els.restaurantId.value = data.restaurantId;
  if (data.integrationKey) els.integrationKey.value = data.integrationKey;
});

els.saveBtn.addEventListener("click", () => {
  chrome.storage.local.set(
    {
      apiUrl: els.apiUrl.value.trim().replace(/\/+$/, ""),
      restaurantId: els.restaurantId.value.trim(),
      integrationKey: els.integrationKey.value.trim()
    },
    () => log("Ayarlar kaydedildi.")
  );
});

els.sendBtn.addEventListener("click", () => {
  const apiUrl = els.apiUrl.value.trim().replace(/\/+$/, "");
  const restaurantId = els.restaurantId.value.trim();
  const integrationKey = els.integrationKey.value.trim();
  const extId = els.externalOrderId.value.trim() || `EXT-${Date.now()}`;

  if (!restaurantId || !integrationKey) {
    log("Hata: Restaurant ID ve X-Integration-Key zorunludur.");
    return;
  }

  const payload = {
    restaurantId,
    sourcePlatform: els.platform.value,
    externalOrderId: extId,
    fullAddress: els.fullAddress.value.trim(),
    subtotalAmount: parseFloat(els.subtotalAmount.value) || 0
  };

  log("Gönderiliyor...");

  chrome.runtime.sendMessage(
    {
      type: "SEND_ORDER",
      apiUrl,
      integrationKey,
      idempotencyKey: `idem-${extId}`,
      payload
    },
    (res) => {
      if (chrome.runtime.lastError) {
        log(`Runtime hatası: ${chrome.runtime.lastError.message}`);
        return;
      }
      if (!res || !res.ok) {
        log(`Hata (${res?.status ?? "?"}): ${res?.error ?? "Bilinmeyen hata"}`);
        return;
      }
      log({
        durum: "BAŞARILI",
        orderId: res.data.id,
        orderSource: res.data.orderSource,
        status: res.data.status
      });
    }
  );
});
window.addEventListener("DOMContentLoaded", () => {
const BASE = "http://localhost:8080";
const COMPANY_ID = "e8d76afd-742b-4bc1-9fe5-379bb5d9897d";
const btn = document.getElementById("btnExtRefreshReports");
const out = document.getElementById("extReportsOutput");
if (!btn || !out) return;

btn.addEventListener("click", async () => {
out.textContent = "Yükleniyor...";
try {
  const [estRes, setRes] = await Promise.all([
    fetch(`${BASE}/api/reports/payout-estimates?companyId=${COMPANY_ID}`),
    fetch(`${BASE}/api/reports/courier-settlement?companyId=${COMPANY_ID}`)
  ]);
  const est = await estRes.json();
  const set = await setRes.json();
  if (!estRes.ok || !setRes.ok) {
    out.textContent = JSON.stringify({ est, set }, null, 2);
    return;
  }
  const policies = est.policies || [];
  const courierPol = policies.find(p => p.target_type === "COURIER");
  const estimates = (est.restaurants || []).map(r => {
    const weekly = r.weekly_count || 0;
    const restPol = policies.find(p => p.target_type === "RESTAURANT");
    const cEst = courierPol && courierPol.billing_cycle === "PER_PACKAGE"
      ? `${(weekly * Number(courierPol.rate_amount)).toFixed(2)} TRY`
      : "Politika yok";
    const rEst = restPol && restPol.billing_cycle === "PER_PACKAGE"
      ? `${(weekly * Number(restPol.rate_amount)).toFixed(2)} TRY`
      : "Politika yok";
    return { restaurant_id: r.restaurant_id, weekly, courier_estimate: cEst, restaurant_estimate: rEst };
  });
  out.textContent = JSON.stringify({ couriers: set.couriers || [], estimates }, null, 2);
  renderSummaryCards({ couriers: set.couriers || [], estimates });
} catch (e) {
  out.textContent = "Bağlantı hatası: " + String(e);
}
});
});
function renderSummaryCards(summary) {
  const host = document.getElementById("summaryCards");
  if (!host) return;
  const c = (summary && summary.couriers && summary.couriers[0]) || null;
  const e = (summary && summary.estimates && summary.estimates[0]) || null;
  const cashText = c
    ? `Kasa: Tahsilat ${c.collected_cash} | Teslim ${c.handed_over} | Kalan ${c.due_to_store} TRY`
    : "Kasa: Veri yok";
  const estText = e
    ? `Hakediş (${e.weekly} pkt): Kurye ${e.courier_estimate} | Restoran ${e.restaurant_estimate}`
    : "Hakediş: Veri yok";
  host.textContent = `${cashText} — ${estText}`;
}