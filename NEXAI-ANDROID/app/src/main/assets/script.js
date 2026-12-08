const promptBox = document.getElementById("prompt");
const messagesBox = document.getElementById("messages");
const welcome = document.getElementById("welcome");
const sendBtn = document.getElementById("sendBtn");
const stopBtn = document.getElementById("stopBtn");
const historyBox = document.getElementById("history");

let conversation = [];
let chats = [];
let busy = false;
let generationId = 0;
let activeReply = "";
let activeResponseBox = null;
let activePrompt = "";
let activeGenerationId = 0;
let modelLoaded = false;
let returningUser = false;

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

function connectModel() {
    if (!window.NexaiAndroid) {
        alert("Native Android bridge is unavailable.");
        return;
    }

    if (NexaiAndroid.hasDownloadedModel()) {
        const btn = document.getElementById("connectBtn");
        if (btn) btn.textContent = "Connecting...";
        NexaiAndroid.connectSavedModel();
    } else {
        selectModel();
    }
}

function selectModel() {
    if (window.NexaiAndroid) {
        NexaiAndroid.selectModel();
    } else {
        alert("Native Android bridge is unavailable.");
    }
}

window.onModelDownloading = function() {
    const btn = document.getElementById("modelBtn");
    if (btn) btn.textContent = "Downloading 0%";
    const connectBtn = document.getElementById("connectBtn");
    if (connectBtn) connectBtn.textContent = "Downloading 0%";
};


window.onModelDownloadProgress = function(percent) {
    const btn = document.getElementById("modelBtn");
    const connectBtn = document.getElementById("connectBtn");
    if (btn) btn.textContent = "Downloading " + percent + "%";
    if (connectBtn) connectBtn.textContent = "Downloading " + percent + "%";
};

window.onModelSelected = function() {
    returningUser = true;
    const gate = document.getElementById("modelGate");
    const btn = document.getElementById("modelBtn");
    const connectBtn = document.getElementById("connectBtn");

    if (gate) gate.style.display = "flex";
    if (btn) btn.textContent = "Connect Model";
    if (connectBtn) connectBtn.textContent = "Connect Model";
};

window.onModelLoading = function() {
    const btn = document.getElementById("modelBtn");
    if (btn) btn.textContent = "Loading...";
    const connectBtn = document.getElementById("connectBtn");
    if (connectBtn) connectBtn.textContent = "Loading...";
};

window.onModelReady = function() {
    modelLoaded = true;
    const btn = document.getElementById("modelBtn");
    if (btn) btn.textContent = "Model Ready";
    const gate = document.getElementById("modelGate");
    if (gate) gate.style.display = "none";
    addMessage("assistant", "NEXAI model loaded successfully. You can now chat offline.");
};

window.onNativeToken = function(token, id) {
    if (id !== activeGenerationId || id !== generationId) return;

    activeReply += token;

    if (activeResponseBox) {
        activeResponseBox.textContent = activeReply;
    }
};

function finishGeneration(id) {
    if (id !== activeGenerationId) return;

    if (id === generationId && activeReply.trim()) {
        conversation.push({
            role: "assistant",
            content: activeReply
        });
        updateHistory(activePrompt);
    }

    if (id === generationId && activeResponseBox && !activeReply.trim()) {
        activeResponseBox.textContent = "Generation finished without a response.";
    }

    if (id === generationId && activeResponseBox) {
        activeResponseBox.parentElement.classList.remove("generating");
    }

    busy = false;
    activeResponseBox = null;
    activeReply = "";
    activePrompt = "";

    sendBtn.hidden = false;
    sendBtn.disabled = false;
    stopBtn.hidden = true;
    stopBtn.disabled = false;
    stopBtn.textContent = "■";
    promptBox.focus();
}

window.onNativeComplete = function(id) {
    finishGeneration(id);
};

window.onNativeError = function(error, id) {
    if (id === 0) {
        const btn = document.getElementById("modelBtn");
        if (btn) btn.textContent = returningUser ? "Connect Model" : "Download Model";
        const connectBtn = document.getElementById("connectBtn");
        if (connectBtn) connectBtn.textContent = "Connect Model";
        addMessage("assistant", "Model error: " + error);
        return;
    }

    if (id !== activeGenerationId) return;

    if (id === generationId && activeResponseBox) {
        activeResponseBox.textContent =
            activeReply || ("Error: " + error);
        activeResponseBox.parentElement.classList.remove("generating");
    }

    busy = false;
    activeResponseBox = null;
    activeReply = "";
    sendBtn.hidden = false;
    sendBtn.disabled = false;
    stopBtn.hidden = true;
    stopBtn.disabled = false;
    stopBtn.textContent = "■";
};

function sendMessage() {
    const text = promptBox.value.trim();

    if (!text || busy) return;

    if (!modelLoaded) {
        addMessage("assistant", "Please tap Load Model and select your GGUF model first.");
        return;
    }

    if (!window.NexaiAndroid) {
        addMessage("assistant", "Native Android bridge is unavailable.");
        return;
    }

    busy = true;
    const currentGeneration = ++generationId;
    activeGenerationId = currentGeneration;
    activeReply = "";
    activePrompt = text;

    promptBox.value = "";
    promptBox.style.height = "auto";

    addMessage("user", text);
    conversation.push({ role: "user", content: text });

    activeResponseBox = addMessage("assistant", "Thinking...");
    activeResponseBox.parentElement.classList.add("generating");

    sendBtn.hidden = true;
    stopBtn.hidden = false;

    try {
        NexaiAndroid.sendPrompt(text, 256, currentGeneration);
    } catch (error) {
        window.onNativeError(error.message || "Could not start generation.", currentGeneration);
    }
}

function stopGeneration() {
    if (busy && window.NexaiAndroid) {
        NexaiAndroid.stopGeneration();
        stopBtn.disabled = true;
        stopBtn.textContent = "Stopping";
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
    if (busy && window.NexaiAndroid) {
        NexaiAndroid.stopGeneration();
    }

    generationId++;
    conversation = [];
    messagesBox.innerHTML = "";
    welcome.style.display = "block";
    promptBox.value = "";

    if (!busy) {
        sendBtn.hidden = false;
        stopBtn.hidden = true;
    }

    stopBtn.disabled = false;
    stopBtn.textContent = "■";

    document.querySelectorAll(".history-item").forEach(item => {
        item.classList.remove("active");
    });
}

function updateHistory(text) {
    if (chats.length === 0 || chats[chats.length - 1] !== text) {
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
    promptBox.style.height = Math.min(promptBox.scrollHeight, 130) + "px";
});

document.addEventListener("click", function(event) {
    const sidebar = document.querySelector(".sidebar");
    const menu = document.querySelector(".menu");

    if (sidebar.classList.contains("open") &&
        !sidebar.contains(event.target) &&
        !menu.contains(event.target)) {
        closeSidebar();
    }
});

window.addEventListener("keydown", function(event) {
    if (event.key === "Escape") closeSidebar();
});

window.addEventListener("popstate", function() {
    closeSidebar();
});


// Show Connect Model screen on returning launches
try {
    if (window.NexaiAndroid && NexaiAndroid.hasDownloadedModel()) {
        returningUser = true;
        const gate = document.getElementById("modelGate");
        const btn = document.getElementById("modelBtn");
        if (gate) gate.style.display = "flex";
        if (btn) btn.textContent = "Connect Model";
    }
} catch (error) {
    console.log("Saved model check failed:", error);
}
