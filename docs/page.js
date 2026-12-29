// The sky follows the hour that is being read.
const seen = new IntersectionObserver(all => { for (const e of all) if (e.isIntersecting) document.body.dataset.sky = e.target.dataset.skyOf }, { rootMargin: "-48% 0px -48% 0px" })
document.querySelectorAll("[data-sky-of]").forEach(x => seen.observe(x))
// The newest version, straight from the file that every Tara reads. Without it the buttons lead to the release page.
fetch("https://raw.githubusercontent.com/akhileshchandaluri/Tara/main/news.json").then(r => r.json()).then(n => {
  if (!/^https:\/\/github\.com\/akhileshchandaluri\/Tara\/releases\//.test(n.apk)) return
  document.querySelectorAll("[data-get]").forEach(a => a.href = n.apk); document.querySelectorAll("[data-size]").forEach(s => s.textContent = Math.round(n.size / 1e6) + " MB")
}).catch(() => {})
// Some apps open links in a small browser of their own, where a big download can get stuck. This shows the way out. It is decided here, and nobody hears of it.
const apps = { instagram: "Instagram", fban: "Facebook", fbav: "Facebook", fb_iab: "Facebook", linkedinapp: "LinkedIn", snapchat: "Snapchat", twitter: "X", telegram: "Telegram", pinterest: "Pinterest", "; wv)": "this app" }
const agent = navigator.userAgent.toLowerCase(), app = /android/.test(agent) && Object.keys(apps).find(k => agent.includes(k)), hint = document.getElementById("inside")
if (app && hint) {
  document.getElementById("whose").textContent = apps[app]
  document.getElementById("outside").href = `intent://${location.host}${location.pathname}#Intent;scheme=https;action=android.intent.action.VIEW;category=android.intent.category.BROWSABLE;S.browser_fallback_url=${encodeURIComponent(location.href)};end`
  hint.hidden = false
}
// The phone's own way of sharing where there is one. Everywhere else the link leads to WhatsApp.
const pass = document.getElementById("pass")
if (pass && navigator.share) pass.addEventListener("click", e => {
  e.preventDefault()
  navigator.share({ title: "Tara", text: "Tara does things on your Android phone when you say them. Free, open source and made in India:", url: "https://akhileshchandaluri.github.io/Tara/" }).catch(() => {})
})
