const base = window.WECARE_API_BASE || "";
const msg = document.getElementById("msg");
const show = (text, ok) => { msg.textContent = text; msg.className = "msg " + (ok ? "ok" : "err"); };
const codeBox = document.getElementById("code-box");
const codeInput = document.getElementById("code");

async function call(path, body, token) {
  const headers = { "Content-Type": "application/json" };
  if (token) headers.Authorization = "Bearer " + token;
  const res = await fetch(base + path, { method: "POST", headers, body: JSON.stringify(body) });
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) throw new Error(data?.detail || "Something went wrong. Please try again.");
  return data;
}

// Login asks for the 6-digit code emailed to the account (two-factor). Kept here between the two presses.
let challengeId = null;
// After the code was accepted: the login token, kept in case the user cancels the final "are you sure?".
let verifiedToken = null;

// Arabic keyboards type ٠١٢٣٤٥٦٧٨٩ or ۰۱۲۳۴۵۶۷۸۹: turn them into 0-9.
codeInput.oninput = () => {
  codeInput.value = codeInput.value
    .replace(/[٠-٩]/g, d => String(d.charCodeAt(0) - 0x0660))
    .replace(/[۰-۹]/g, d => String(d.charCodeAt(0) - 0x06F0))
    .replace(/\D/g, "").slice(0, 6);
};
// Changing the login details starts over.
document.getElementById("id").oninput = document.getElementById("pw").oninput = () => {
  challengeId = null; verifiedToken = null; codeBox.hidden = true; codeInput.value = "";
};

async function deleteWith(token, password, form) {
  if (!confirm("Delete your We Care account for good? This can't be undone.")) return false;
  await call("/api/auth/delete-account", { password }, token);
  try { localStorage.removeItem("token"); localStorage.removeItem("user"); localStorage.removeItem("deviceToken"); } catch { /* ignore */ }
  form.reset();
  challengeId = null; verifiedToken = null; codeBox.hidden = true;
  show("Your account has been deleted. / تم حذف حسابك.", true);
  return true;
}

document.getElementById("f").onsubmit = async (e) => {
  e.preventDefault();
  const identifier = document.getElementById("id").value.trim();
  const password = document.getElementById("pw").value;
  const go = document.getElementById("go");
  go.disabled = true;
  try {
    let token;
    if (verifiedToken) {
      token = verifiedToken;
    } else if (challengeId) {
      if (codeInput.value.length !== 6) { codeInput.focus(); return; }
      token = verifiedToken = (await call("/api/auth/login/verify", { challengeId, code: codeInput.value, trustDevice: false })).token;
    } else {
      const auth = await call("/api/auth/login", { identifier, password });
      if (auth.twoFactorRequired) {
        challengeId = auth.challengeId;
        codeBox.hidden = false;
        codeInput.focus();
        show("We emailed a 6-digit code to " + (auth.emailHint || "your address") + ". Type it in and press the button again. / "
          + "أرسلنا رمزًا من 6 أرقام إلى بريدك. اكتبه ثم اضغط الزر مرة أخرى.", true);
        return;
      }
      token = auth.token;
    }
    await deleteWith(token, password, e.target);
  } catch (err) {
    show(err.message, false);
    // An expired or locked code means logging in again from the start.
    if (/log in again|expired|too many|try again/i.test(err.message || "")) { challengeId = null; codeBox.hidden = true; codeInput.value = ""; }
  } finally {
    go.disabled = false;
  }
};
