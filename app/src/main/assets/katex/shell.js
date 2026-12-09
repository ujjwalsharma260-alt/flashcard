var DELIMS = [
  {left: "$$", right: "$$", display: true},
  {left: "\\begin{equation}", right: "\\end{equation}", display: true},
  {left: "\\begin{equation*}", right: "\\end{equation*}", display: true},
  {left: "\\begin{align}", right: "\\end{align}", display: true},
  {left: "\\begin{align*}", right: "\\end{align*}", display: true},
  {left: "\\begin{gather}", right: "\\end{gather}", display: true},
  {left: "\\begin{gather*}", right: "\\end{gather*}", display: true},
  {left: "\\[", right: "\\]", display: true},
  {left: "\\(", right: "\\)", display: false},
  {left: "$", right: "$", display: false}
];

function fit() {
  var h = window.innerHeight || document.documentElement.clientHeight;
  if (h > 0) {
    document.documentElement.style.height = h + "px";
    document.body.style.height = h + "px";
  }
}
window.addEventListener("resize", fit);
window.addEventListener("load", fit);

function setScroll(on) {
  var h = document.documentElement, b = document.body;
  if (on) { h.style.overflowY = "auto"; b.style.overflowY = "visible"; }
  else { h.style.overflowY = "hidden"; b.style.overflowY = "hidden"; window.scrollTo(0, 0); }
}

function setContent(html, dark) {
  setScroll(false);
  fit();
  document.body.style.color = dark ? "#ECECEC" : "#111111";
  var c = document.getElementById("c");
  c.innerHTML = html;
  try { renderMathInElement(c, {delimiters: DELIMS, throwOnError: false}); } catch (e) {}
  fit();
  setTimeout(fit, 60);
}
