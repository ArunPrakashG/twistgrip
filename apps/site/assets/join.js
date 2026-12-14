// The link's secret stays in the fragment, so it never reaches the server. This only hands it to the app.
(function () {
  var token = location.hash.slice(1);
  var open = document.getElementById("open-app");
  if (open && /^[A-Za-z0-9_-]+$/.test(token)) open.href = "twistgrip://join/" + token;
})();
