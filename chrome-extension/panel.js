const $ = (id) => document.getElementById(id);
const keys = ["apiUrl", "companyId", "courierId", "orderId"];

function show(data) {
  $("out").textContent = typeof data === "string" ? data : JSON.stringify(data, null, 2);
}

function cfg() {
  return {
    apiUrl: $("apiUrl").value.trim().replace(/\/+$/, ""),
    companyId: $("companyId").value.trim(),
    courierId: $("courierId").value.trim(),
    orderId: $("orderId").value.trim()
  };
}

chrome.storage.local.get(keys, (d) => {
  for (const k of keys) {
    if (d[k]) $(k).value = d[k];
  }
});

$("saveCfg").onclick = () => {
  chrome.storage.local.set(cfg(), () => show("ID'ler kaydedildi."));
};

async function callApi(path, method = "GET", body = null) {
  const { apiUrl } = cfg();
  const res = await fetch(`${apiUrl}${path}`, {
    method,
    headers: body ? { "Content-Type": "application/json" } : {},
    body: body ? JSON.stringify(body) : null
  });
  const text = await res.text();
  if (!res.ok) {
    throw new Error(`HTTP ${res.status}: ${text}`);
  }
  return text ? JSON.parse(text) : null;
}

$("listPool").onclick = async () => {
  try {
    const { companyId } = cfg();
    show(await callApi(`/api/pool/orders?companyId=${encodeURIComponent(companyId)}`));
  } catch (e) { show(String(e)); }
};

$("pushPool").onclick = async () => {
  try {
    const { orderId } = cfg();
    show(await callApi(`/api/pool/orders/${encodeURIComponent(orderId)}/push`, "POST"));
  } catch (e) { show(String(e)); }
};

$("claimNext").onclick = async () => {
  try {
    const { companyId, courierId } = cfg();
    const res = await callApi(
      `/api/pool/orders/claim-next?companyId=${encodeURIComponent(companyId)}&courierId=${encodeURIComponent(courierId)}`,
      "POST"
    );
    if (res?.id) {
      $("orderId").value = res.id;
      chrome.storage.local.set({ orderId: res.id });
    }
    show(res);
  } catch (e) { show(String(e)); }
};

$("cashSummary").onclick = async () => {
  try {
    const { companyId, courierId } = cfg();
    show(await callApi(`/api/cash-ledger/summary?companyId=${encodeURIComponent(companyId)}&courierId=${encodeURIComponent(courierId)}`));
  } catch (e) { show(String(e)); }
};

$("addCash").onclick = async () => {
  try {
    const { companyId, courierId, orderId } = cfg();
    const payload = {
      companyId,
      courierId,
      orderId: orderId || null,
      entryType: $("entryType").value,
      amount: parseFloat($("cashAmount").value),
      note: "Panel uzerinden kayit"
    };
    show(await callApi("/api/cash-ledger", "POST", payload));
  } catch (e) { show(String(e)); }
};
function requireCompanyId() {
  const { companyId } = cfg();
  if (!companyId) {
    show("Önce Company ID girin.");
    return null;
  }
  return companyId;
}

async function downloadCsv(path, filename) {
  const { apiUrl } = cfg();
  const res = await fetch(`${apiUrl}${path}`);
  if (!res.ok) throw new Error(`HTTP ${res.status}: ${await res.text()}`);
  const blob = await res.blob();
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
  show(`${filename} indirildi.`);
}

function buildReportQuery(companyId, includeDates = true) {
const params = new URLSearchParams({ companyId });
if (includeDates) {
const from = $("reportFrom")?.value?.trim();
const to = $("reportTo")?.value?.trim();
if (from) params.set("from", from);
if (to) params.set("to", to);
}
return params.toString();
}

$("reportReconcile")?.addEventListener("click", async () => {
  try {
    const companyId = requireCompanyId();
    if (!companyId) return;
    show(await callApi(`/api/reports/courier-reconciliation?${buildReportQuery(companyId)}`));
  } catch (e) { show(String(e)); }
});

$("reportSettlement")?.addEventListener("click", async () => {
  try {
    const companyId = requireCompanyId();
    if (!companyId) return;
    show(await callApi(`/api/reports/courier-settlement?${buildReportQuery(companyId)}`));
  } catch (e) { show(String(e)); }
});

$("reportPayout")?.addEventListener("click", async () => {
  try {
    const companyId = requireCompanyId();
    if (!companyId) return;
    show(await callApi(`/api/reports/payout-estimates?companyId=${encodeURIComponent(companyId)}`));
  } catch (e) { show(String(e)); }
});

$("exportSettlementCsv")?.addEventListener("click", async () => {
  try {
    const companyId = requireCompanyId();
    if (!companyId) return;
    await downloadCsv(`/api/reports/courier-settlement/export?${buildReportQuery(companyId)}`, "courier-settlement.csv");
  } catch (e) { show(String(e)); }
});
