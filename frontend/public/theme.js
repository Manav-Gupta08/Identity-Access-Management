;(function () {
  var theme = 'dark'
  try {
    theme = localStorage.getItem('theme') === 'light' ? 'light' : 'dark'
  } catch (_) {
    // Storage can be unavailable; the default theme still applies.
  }
  document.documentElement.dataset.theme = theme
})()
