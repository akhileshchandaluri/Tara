// The sky follows the hour that is being read.
const seen = new IntersectionObserver(all => { for (const e of all) if (e.isIntersecting) document.body.dataset.sky = e.target.dataset.skyOf }, { rootMargin: "-48% 0px -48% 0px" })
document.querySelectorAll("[data-sky-of]").forEach(x => seen.observe(x))
// The newest version, straight from the file that every Tara reads. Without it the buttons lead to the release page.
fetch("https://raw.githubusercontent.com/akhileshchandaluri/Tara/main/news.json").then(r => r.json()).then(n => {
  if (!/^https:\/\/github\.com\/akhileshchandaluri\/Tara\/releases\//.test(n.apk)) return
  document.querySelectorAll("[data-get]").forEach(a => a.href = n.apk); document.querySelectorAll("[data-size]").forEach(s => s.textContent = Math.round(n.size / 1e6) + " MB")
}).catch(() => {})
