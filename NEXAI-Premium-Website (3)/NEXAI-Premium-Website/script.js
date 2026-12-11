// NEXAI landing page interactions. Download links use the NEXAI tracking Worker.
document.getElementById("year").textContent = new Date().getFullYear();

document.querySelectorAll('a[href="https://nexai-download-tracker.comage.workers.dev/download"]').forEach((link) => {
  link.addEventListener("click", () => {
    // The request is counted by the Cloudflare Worker when the download endpoint is requested.
    // Avoid blocking navigation or changing the download URL.
  });
});