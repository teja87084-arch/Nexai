const API_URL = "http://127.0.0.1:3000/api/chat";

const promptBox = document.getElementById("prompt");
const messagesBox = document.getElementById("messages");
const welcome = document.getElementById("welcome");
const sendBtn = document.getElementById("sendBtn");
const stopBtn = document.getElementById("stopBtn");
const historyBox = document.getElementById("history");

let conversation = [];
let chats = [];
let busy = false;
let activeController = null;
let generationId = 0;

function addMessage(role, content) {
  welcome.style.display = "none";

  const wrapper = document.createElement("div");
  wrapper.className = `message ${role}`;

  const label = document.createElement("div");
  label.className = "message-label";
  label.textContent = role === "user" ? "YOU" : "NEXAI";

  const body = document.createElement("div");
  body.className = "message-content";
  body.textContent = content;

  wrapper.append(label, body);
  messagesBox.appendChild(wrapper);

  document.getElementById("chatArea").scrollTop =
    document.getElementById("chatArea").scrollHeight;

  return body;
}

async function sendMessage() {
  const text = promptBox.value.trim();

  if (!text || busy) return;

  busy = true;
  const currentGeneration = ++generationId;
  activeController = new AbortController();

  sendBtn.disabled = true;
  sendBtn.hidden = true;
  stopBtn.hidden = false;

  promptBox.value = "";
  promptBox.style.height = "auto";

  addMessage("user", text);

  conversation.push({
    role: "user",
    content: text
  });

  const responseBox = addMessage("assistant", "Thinking...");
  responseBox.parentElement.classList.add("generating");

  let reply = "";

  try {
    const response = await fetch(API_URL, {
      method: "POST",
      headers: {
        "Content-Type": "application/json"
      },
      signal: activeController.signal,
      body: JSON.stringify({
        model: "gemma",
        messages: conversation.slice(-6),
        temperature: 0.7,
        max_tokens: 256,
        stream: true
      })
    });

    if (!response.ok) {
      throw new Error(`API error: ${response.status}`);
    }

    if (!response.body) {
      throw new Error("Streaming is not supported by this browser.");
    }

    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    let buffer = "";

    responseBox.textContent = "";

    function processLine(line) {
      line = line.trim();

      if (!line.startsWith("data:")) return;

      const data = line.slice(5).trim();

      if (!data || data === "[DONE]") return;

      try {
        const chunk = JSON.parse(data);
        const token = chunk.choices?.[0]?.delta?.content;

        if (token) {
          reply += token;

          if (!window._nexaiRenderPending) {
            window._nexaiRenderPending = true;

            requestAnimationFrame(() => {
              responseBox.textContent = reply;
              window._nexaiRenderPending = false;
            });
          }
        }
      } catch (error) {
        console.warn("Invalid streaming chunk:", error);
      }
    }

    while (true) {
      const { value, done } = await reader.read();
      if (done) break;

      buffer += decoder.decode(value, { stream: true });

      const lines = buffer.split("\n");
      buffer = lines.pop() || "";

      for (const line of lines) {
        processLine(line);
      }
    }

    buffer += decoder.decode();

    if (buffer.trim()) {
      processLine(buffer);
    }

    responseBox.textContent = reply;

    if (!reply) {
      throw new Error("Gemma returned an empty response.");
    }

    conversation.push({
      role: "assistant",
      content: reply
    });

    updateHistory(text);

  } catch (error) {
    if (error.name === "AbortError") {
      const partial = responseBox.textContent;

      if (currentGeneration === generationId) {
        if (partial && partial !== "Thinking...") {
          conversation.push({
            role: "assistant",
            content: partial
          });
        } else if (conversation.at(-1)?.role === "user") {
          conversation.pop();
        }

        if (!partial || partial === "Thinking...") {
          responseBox.textContent = "Generation stopped.";
        }
      }
    } else {
      responseBox.textContent =
        "Connection failed. Check whether the Gemma server is running on port 8080.\n\n" +
        error.message;

      if (currentGeneration === generationId &&
          conversation.at(-1)?.role === "user") {
        conversation.pop();
      }
    }
  }

  responseBox.parentElement.classList.remove("generating");

  if (currentGeneration === generationId) {
    busy = false;
    activeController = null;
    sendBtn.hidden = false;
    sendBtn.disabled = false;
    stopBtn.hidden = true;
    promptBox.focus();
  }
}

function stopGeneration() {
  if (activeController && busy) {
    activeController.abort();
  }
}

function handleKey(event) {
  if (event.key === "Enter" && !event.shiftKey) {
    event.preventDefault();
    sendMessage();
  }
}

function suggest(text) {
  promptBox.value = text;
  sendMessage();
}

function newChat() {
  generationId++;

  if (activeController) {
    activeController.abort();
    activeController = null;
  }

  busy = false;
  sendBtn.hidden = false;
  sendBtn.disabled = false;
  stopBtn.hidden = true;

  conversation = [];
  messagesBox.innerHTML = "";
  welcome.style.display = "block";
  promptBox.value = "";

  document.querySelectorAll(".history-item").forEach(item => {
    item.classList.remove("active");
  });
}

function updateHistory(text) {
  if (chats.length === 0 ||
      chats[chats.length - 1] !== text) {
    chats.push(text.slice(0, 35));
  }

  historyBox.innerHTML = "";

  chats.slice(-15).reverse().forEach(title => {
    const item = document.createElement("div");
    item.className = "history-item";
    item.textContent = title;
    historyBox.appendChild(item);
  });
}

function toggleSidebar() {
  const sidebar = document.querySelector(".sidebar");
  const menu = document.querySelector(".menu");

  sidebar.classList.toggle("open");
  const isOpen = sidebar.classList.contains("open");

  menu.textContent = isOpen ? "✕" : "☰";
  menu.setAttribute("aria-label", isOpen ? "Close menu" : "Open menu");
}

function closeSidebar() {
  const sidebar = document.querySelector(".sidebar");
  const menu = document.querySelector(".menu");

  sidebar.classList.remove("open");
  menu.textContent = "☰";
  menu.setAttribute("aria-label", "Open menu");
}

promptBox.addEventListener("input", () => {
  promptBox.style.height = "auto";
  promptBox.style.height =
    Math.min(promptBox.scrollHeight, 130) + "px";
});


document.addEventListener("click", function(event) {
  const sidebar = document.querySelector(".sidebar");
  const menu = document.querySelector(".menu");

  if (
    sidebar.classList.contains("open") &&
    !sidebar.contains(event.target) &&
    !menu.contains(event.target)
  ) {
    closeSidebar();
  }
});

window.addEventListener("keydown", function(event) {
  if (event.key === "Escape") closeSidebar();
});

window.addEventListener("popstate", function() {
  closeSidebar();
});
