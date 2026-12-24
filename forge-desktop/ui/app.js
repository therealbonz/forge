(() => {
  const NONCE = window.__FORGE_NONCE__;
  const state = {
    config: { backend_url: "https://forge.therealbonz.com", api_token: "", runner: "local", workspace_id: "billing-api", ftp_host: "forge.therealbonz.com", ftp_port: "21", ftp_user: "forgeftp", ftp_pass: "", ftp_tls: true },
    workspaces: [],
    agents: [],
    approvals: [],
    policies: [],
    messages: [],
    diffs: [],
    diffNotes: {},
    activeDiffId: null,
    activeRepo: null,
    pipeline: [],
    shellHost: "vps",
    terminalLines: [{ kind: "META", text: "Forge Desktop Shell ready. Switch between VPS Sandbox and Local PC PowerShell." }],
    ftpPath: "/",
    ftpConnected: false,
    ws: null,
    seenGates: new Set(),
    modalCallback: null,
    chatMode: "agent",
    localChat: [],
    availableModels: [],
    selectedModel: "",
  };

  const QUICK_VPS = ["ls -la", "pwd", "whoami", "git status", "df -h", "free -m", "uname -a", "ps aux | head -n 15", "uptime", "date", "env | sort"];
  const QUICK_PC = ["Get-Location", "Get-ChildItem", "git status", "ollama list", "ollama ps", "ipconfig", "whoami", "nvidia-smi", "Get-Process | Sort CPU -Desc | Select -First 10", "docker ps"];

  const $ = (id) => document.getElementById(id);

  function headers(extra = {}) {
    return Object.assign({ "X-Forge-Desktop-Nonce": NONCE, "Content-Type": "application/json" }, extra);
  }

  async function api(path, opts = {}) {
    const res = await fetch(path, { ...opts, headers: headers(opts.headers || {}) });
    const text = await res.text();
    let json = {};
    try { json = text ? JSON.parse(text) : {}; } catch { json = { raw: text }; }
    if (!res.ok && !opts.allowError) {
      throw new Error(json.error || `HTTP ${res.status}`);
    }
    return { ok: res.ok, status: res.status, data: json };
  }

  function toast(msg, ms = 3200) {
    const el = $("toast");
    el.textContent = msg;
    el.classList.remove("hidden");
    clearTimeout(toast._t);
    toast._t = setTimeout(() => el.classList.add("hidden"), ms);
  }

  function notifyDesktop(title, body) {
    if ("Notification" in window && Notification.permission === "granted") {
      new Notification(title, { body });
    }
  }

  function openModal(title, body, code, confirmText, onConfirm) {
    $("modal-title").textContent = title;
    $("modal-body").textContent = body;
    const codeEl = $("modal-code");
    if (code) { codeEl.textContent = code; codeEl.classList.remove("hidden"); } else { codeEl.classList.add("hidden"); }
    $("modal-confirm").textContent = confirmText || "Confirm";
    state.modalCallback = onConfirm;
    $("modal-overlay").classList.remove("hidden");
  }

  function closeModal() {
    $("modal-overlay").classList.add("hidden");
    state.modalCallback = null;
  }

  function setConnStatus(kind, text) {
    $("conn-dot").className = `dot ${kind}`;
    $("conn-label").textContent = text;
  }

  function switchTab(tab) {
    document.querySelectorAll(".nav-item").forEach((b) => b.classList.toggle("active", b.dataset.tab === tab));
    document.querySelectorAll(".tab-view").forEach((s) => s.classList.toggle("active", s.id === `tab-${tab}`));
    const titles = { command: "Command", review: "Review", agents: "Agents", shell: "Shell", ftp: "FTPS Client", infra: "Infra & Settings" };
    $("top-title").textContent = titles[tab] || tab;
  }

  function switchReviewSubtab(sub) {
    document.querySelectorAll(".subtab").forEach((b) => b.classList.toggle("active", b.dataset.subtab === sub));
    document.querySelectorAll(".subview").forEach((s) => s.classList.toggle("active", s.id === `review-${sub}`));
  }

  function activeWorkspace() {
    return state.workspaces.find((w) => w.id === state.config.workspace_id) || state.workspaces[0] || { id: "billing-api", repos: [] };
  }

  function renderAll() {
    const ws = activeWorkspace();
    const wsSel = $("workspace-select");
    if (wsSel) {
      const list = state.workspaces.length ? state.workspaces : [ws];
      wsSel.innerHTML = "";
      list.forEach((w) => {
        const opt = document.createElement("option");
        opt.value = w.id;
        opt.textContent = `${w.org ? w.org + "/" : ""}${w.name || w.id}`;
        wsSel.appendChild(opt);
      });
      wsSel.value = ws.id || state.config.workspace_id;
    }
    $("btn-runner-toggle").textContent = `Runner: ${state.config.runner === "local" ? "Local Ollama" : "VPS"}`;
    renderPipeline();
    renderChat();
    renderRepoDropdown();
    renderModelDropdown();
    renderDiffs();
    renderApprovals();
    renderGitHubRepos();
    renderAgents();
    renderPolicies();
    renderShellQuick();
    renderTerminal();
  }

  async function openExternal(url) {
    if (!url) return;
    try {
      await api("/desktop/open-url", { method: "POST", body: JSON.stringify({ url }) });
    } catch {
      window.open(url, "_blank");
    }
  }

  function renderModelDropdown() {
    const sel = $("model-select");
    const prev = state.selectedModel || sel.value;
    sel.innerHTML = `<option value="">Default model</option>`;
    (state.availableModels || []).forEach((m) => {
      const opt = document.createElement("option");
      opt.value = m;
      opt.textContent = m;
      sel.appendChild(opt);
    });
    if (prev && state.availableModels.includes(prev)) {
      sel.value = prev;
    }
  }

  function renderPipeline() {
    const el = $("pipeline-strip");
    el.innerHTML = "";
    (state.pipeline || []).forEach((s) => {
      const span = document.createElement("span");
      span.className = `pipe-step ${s.status || "pending"}`;
      span.textContent = s.label;
      el.appendChild(span);
    });
  }

  function renderChat() {
    const feed = $("chat-feed");
    feed.innerHTML = "";
    const activeMsgs = state.chatMode === "local" ? state.localChat : state.messages;
    if (!activeMsgs.length) {
      const empty = document.createElement("div");
      empty.className = "muted";
      empty.textContent = state.chatMode === "local"
        ? "Direct PC Ollama chat (127.0.0.1:11434) — works even when the VPS is offline. Pick a model and send a message."
        : "Connect to your Forge server in Infra, then send a task command below.";
      feed.appendChild(empty);
      return;
    }
    activeMsgs.forEach((m) => {
      const card = document.createElement("div");
      card.className = `msg ${m.isUser ? "user" : "agent"}`;
      const head = document.createElement("div");
      head.className = "msg-head";
      head.innerHTML = `<strong>${esc(m.senderLabel || (m.isUser ? "You" : "Agent"))}</strong><span>${esc(m.timestamp || "")}</span>${m.via ? `<span>· ${esc(m.via)}</span>` : ""}`;
      if (m.badge) {
        const b = document.createElement("span");
        b.className = `msg-badge ${m.badgePositive === false ? "neg" : ""}`;
        b.textContent = m.badge;
        head.appendChild(b);
      }
      card.appendChild(head);
      const body = document.createElement("div");
      body.style.whiteSpace = "pre-wrap";
      body.textContent = m.text || "";
      card.appendChild(body);
      if (Array.isArray(m.steps) && m.steps.length) {
        const steps = document.createElement("div");
        steps.className = "msg-steps";
        m.steps.forEach((st) => {
          const line = document.createElement("div");
          line.className = `msg-step ${st.status || ""}`;
          line.textContent = `${st.status === "done" ? "✓" : st.status === "running" ? "●" : "○"} ${st.label}`;
          steps.appendChild(line);
        });
        card.appendChild(steps);
      }
      const extPrUrl = (m.linkAction && m.linkAction.externalUrl)
        || (String(m.text || "").match(/https:\/\/github\.com\/[a-zA-Z0-9_.-]+\/[a-zA-Z0-9_.-]+\/pull\/\d+/) || [null])[0];
      if (extPrUrl) {
        const btn = document.createElement("button");
        btn.className = "msg-link";
        btn.textContent = (m.linkAction && m.linkAction.label) || "Open PR on GitHub ↗";
        btn.onclick = () => openExternal(extPrUrl);
        card.appendChild(btn);
      } else if (m.linkAction && m.linkAction.label) {
        const btn = document.createElement("button");
        btn.className = "msg-link";
        btn.textContent = m.linkAction.label;
        btn.onclick = () => {
          switchTab("review");
          switchReviewSubtab(m.linkAction.reviewTab === "REPOS" ? "github" : "diffs");
        };
        card.appendChild(btn);
      }
      if (m.approvalId) {
        const btn = document.createElement("button");
        btn.className = "msg-link";
        btn.textContent = "Open approval gate →";
        btn.onclick = () => { switchTab("review"); switchReviewSubtab("approvals"); };
        card.appendChild(btn);
      }
      feed.appendChild(card);
    });
    feed.scrollTop = feed.scrollHeight;
  }

  function renderRepoDropdown() {
    const sel = $("repo-select");
    const prev = sel.value;
    const repos = (activeWorkspace().repos || []).filter((r) => (r.fullName || "").includes("/"));
    sel.innerHTML = `<option value="">Auto / repo in prompt</option>`;
    repos.forEach((r) => {
      const opt = document.createElement("option");
      opt.value = r.fullName;
      opt.textContent = `${r.fullName} (${r.branch || "main"})`;
      sel.appendChild(opt);
    });
    if (prev && repos.some((r) => r.fullName === prev)) sel.value = prev;
  }

  function renderDiffs() {
    const list = $("diff-file-list");
    list.innerHTML = "";
    if (!state.diffs.length) {
      list.innerHTML = `<div class="muted tiny">No coding-agent diffs yet.</div>`;
      $("diff-header").textContent = "No diff loaded";
      $("diff-lines").innerHTML = "";
      $("diff-notes-list").innerHTML = "";
      return;
    }
    if (!state.activeDiffId || !state.diffs.some((d) => d.id === state.activeDiffId)) {
      state.activeDiffId = state.diffs[0].id;
    }
    state.diffs.forEach((f) => {
      const btn = document.createElement("button");
      btn.className = `list-item ${f.id === state.activeDiffId ? "active" : ""}`;
      btn.innerHTML = `<div>${esc(f.path)}</div><div class="add-del"><span class="add">+${f.additions || 0}</span> <span class="del">-${f.deletions || 0}</span></div>`;
      btn.onclick = () => { state.activeDiffId = f.id; renderDiffs(); };
      list.appendChild(btn);
    });
    const active = state.diffs.find((d) => d.id === state.activeDiffId);
    $("diff-header").textContent = `${active.path} (+${active.additions || 0} / -${active.deletions || 0})`;
    const pre = $("diff-lines");
    pre.innerHTML = "";
    (active.lines || []).forEach((ln) => {
      const row = document.createElement("div");
      row.className = `diff-ln ${ln.type || "CONTEXT"}`;
      row.innerHTML = `<span class="diff-num">${esc(ln.lineNumber || "")}</span><span>${esc(ln.content || "")}</span>`;
      pre.appendChild(row);
    });
    const notes = state.diffNotes[active.id] || [];
    $("diff-notes-list").innerHTML = notes.map((n) => `<div>• ${esc(n)}</div>`).join("");
  }

  function renderApprovals() {
    const pendingCount = state.approvals.filter((g) => g.status === "PENDING").length;
    const badge = $("nav-gate-badge");
    badge.textContent = pendingCount;
    badge.classList.toggle("hidden", pendingCount === 0);
    $("sub-gate-count").textContent = pendingCount ? `(${pendingCount})` : "";

    const container = $("approvals-list");
    container.innerHTML = "";
    if (!state.approvals.length) {
      container.innerHTML = `<div class="muted">No approval gates yet.</div>`;
      return;
    }
    state.approvals.forEach((g) => {
      const card = document.createElement("div");
      card.className = "card";
      card.innerHTML = `
        <div class="row gap mb">
          <strong>${esc(g.title)}</strong>
          <span class="risk ${esc(g.risk)}">${esc(g.risk)}</span>
          <span class="chip">${esc(g.status)}</span>
        </div>
        <div class="muted">${esc(g.summary)}</div>
        <div class="code-box">${esc(g.commandPreview || "")}</div>
        <div class="muted tiny mb">${esc(g.checksSummary || "")}</div>
      `;
      const actions = document.createElement("div");
      actions.className = "row gap";
      if (g.prUrl) {
        const prBtn = document.createElement("button");
        prBtn.className = "btn-subtle";
        prBtn.textContent = "Open PR on GitHub ↗";
        prBtn.onclick = () => openExternal(g.prUrl);
        actions.appendChild(prBtn);
      }
      if (g.status === "PENDING") {
        const appBtn = document.createElement("button");
        appBtn.className = "btn-primary";
        appBtn.textContent = "Approve & Push PR";
        appBtn.onclick = () => {
          const run = () => resolveApproval(g.id, true);
          if (g.risk === "HIGH") {
            openModal("Approve High-Risk Gate", g.summary, g.commandPreview, "Approve Anyway", run);
          } else {
            run();
          }
        };
        actions.appendChild(appBtn);
        if (g.canRevise || /git push origin forge\//.test(g.commandPreview || "")) {
          const revBtn = document.createElement("button");
          revBtn.className = "btn-subtle";
          revBtn.textContent = "Revise";
          revBtn.onclick = () => {
            state._reviseGateId = g.id;
            $("revise-subtitle").textContent = `Revising: ${g.title}`;
            $("revise-feedback").value = "";
            $("revise-overlay").classList.remove("hidden");
          };
          actions.appendChild(revBtn);
        }
        const rejBtn = document.createElement("button");
        rejBtn.className = "btn-danger";
        rejBtn.textContent = "Reject";
        rejBtn.onclick = () => resolveApproval(g.id, false);
        actions.appendChild(rejBtn);
      }
      if (actions.children.length) card.appendChild(actions);
      container.appendChild(card);
    });
  }

  function renderGitHubRepos() {
    const list = $("repo-list");
    list.innerHTML = "";
    const repos = activeWorkspace().repos || [];
    repos.forEach((r) => {
      const btn = document.createElement("button");
      btn.className = `list-item ${state.activeRepo === r.fullName ? "active" : ""}`;
      btn.innerHTML = `<div><strong>${esc(r.fullName)}</strong></div><div class="muted tiny">${esc(r.branch || "main")} · ${esc(r.updatedAgo || "")}</div>`;
      btn.onclick = () => loadRepoDetail(r.fullName);
      list.appendChild(btn);
    });
  }

  async function loadRepoDetail(fullName) {
    state.activeRepo = fullName;
    renderGitHubRepos();
    const parts = fullName.split("/");
    if (parts.length !== 2) return;
    $("repo-detail").innerHTML = `<div class="muted">Loading ${esc(fullName)}…</div>`;
    try {
      const { data } = await api(`/proxy/api/v1/github/repos/${encodeURIComponent(parts[0])}/${encodeURIComponent(parts[1])}`);
      if (Array.isArray(data.diffs) && data.diffs.length) {
        state.diffs = data.diffs;
        state.activeDiffId = data.diffs[0].id;
        renderDiffs();
      }
      const files = (data.files || []).map((f) => `<div class="ftp-row"><span class="ftp-name">${esc(f.path)}</span><span class="muted tiny">${esc(f.size)}</span></div>`).join("");
      const commits = (data.commits || []).map((c) => `<div class="ftp-row"><code class="add">${esc(c.sha)}</code><span class="ftp-name">${esc(c.message)}</span><span class="muted tiny">${esc(c.timeAgo)}</span></div>`).join("");
      const prs = (data.pulls || []).map((p) => `<div class="ftp-row"><strong>#${p.number}</strong><span class="ftp-name">${esc(p.title)}</span><a class="msg-link" href="${esc(p.url)}" target="_blank">Open</a></div>`).join("");
      $("repo-detail").innerHTML = `
        <h3>${esc(data.fullName)} (${esc(data.branch)})</h3>
        ${prs ? `<h4 class="muted">Open Pull Requests</h4><div class="ftp-list mb">${prs}</div>` : ""}
        <h4 class="muted">Recent Commits</h4><div class="ftp-list mb">${commits || "<div class='muted tiny'>No commits</div>"}</div>
        <h4 class="muted">Files</h4><div class="ftp-list">${files || "<div class='muted tiny'>No files</div>"}</div>
      `;
    } catch (e) {
      $("repo-detail").innerHTML = `<div class="t-ERROR">Failed loading repo: ${esc(e.message)}</div>`;
    }
  }

  function renderAgents() {
    const grid = $("agents-grid");
    grid.innerHTML = "";
    if (!state.agents.length) {
      grid.innerHTML = `<div class="muted">No agents displayed. Click Sync to reload from server.</div>`;
      return;
    }
    state.agents.forEach((a) => {
      const card = document.createElement("div");
      card.className = "card";
      card.innerHTML = `
        <div class="row gap mb"><strong>${esc(a.name)}</strong><span class="chip">${esc(a.status)}</span></div>
        <div class="muted tiny mb">${esc(a.role)}</div>
        <div class="muted tiny mb">VPS: ${esc(a.modelVps)} · Local: ${esc(a.modelLocal)}</div>
      `;
      const row = document.createElement("div");
      row.className = "row gap";
      const pauseBtn = document.createElement("button");
      pauseBtn.className = "btn-subtle";
      pauseBtn.textContent = a.status === "PAUSED" ? "Resume" : "Pause";
      pauseBtn.onclick = async () => {
        const next = a.status === "PAUSED" ? "active" : "paused";
        await api(`/proxy/api/v1/agents/${a.id}`, { method: "PATCH", body: JSON.stringify({ status: next }) });
        a.status = next.toUpperCase();
        renderAgents();
      };
      const autoBtn = document.createElement("button");
      autoBtn.className = "btn-subtle";
      autoBtn.textContent = a.autoMode ? "Auto: ON" : "Auto: OFF";
      autoBtn.onclick = async () => {
        const next = !a.autoMode;
        await api(`/proxy/api/v1/agents/${a.id}`, { method: "PATCH", body: JSON.stringify({ auto_mode: next }) });
        a.autoMode = next;
        renderAgents();
      };
      row.appendChild(pauseBtn);
      row.appendChild(autoBtn);
      card.appendChild(row);
      grid.appendChild(card);
    });
  }

  function renderPolicies() {
    const list = $("policies-list");
    list.innerHTML = "";
    state.policies.forEach((p) => {
      const row = document.createElement("label");
      row.className = "ftp-row toggle-inline";
      row.innerHTML = `<input type="checkbox" ${p.enabled ? "checked" : ""} /> <div><strong>${esc(p.label)}</strong><div class="muted tiny">${esc(p.description)}</div></div>`;
      row.querySelector("input").onchange = async (e) => {
        await api(`/proxy/api/v1/policies/${p.id}`, { method: "PATCH", body: JSON.stringify({ enabled: e.target.checked }) });
        p.enabled = e.target.checked;
        toast(`${p.label}: ${p.enabled ? "enabled" : "disabled"}`);
      };
      list.appendChild(row);
    });
  }

  function renderShellQuick() {
    const el = $("shell-quick");
    el.innerHTML = "";
    const cmds = state.shellHost === "local" ? QUICK_PC : QUICK_VPS;
    cmds.forEach((cmd) => {
      const b = document.createElement("button");
      b.className = "qchip";
      b.textContent = cmd;
      b.onclick = () => runShell(cmd);
      el.appendChild(b);
    });
    $("shell-prompt").textContent = state.shellHost === "local" ? "PS>" : "$";
  }

  function renderTerminal() {
    const out = $("terminal-out");
    out.innerHTML = state.terminalLines.map((ln) => `<div class="t-${esc(ln.kind || "OUTPUT")}">${esc(ln.text)}</div>`).join("");
    out.scrollTop = out.scrollHeight;
  }

  async function runShell(command, allowGuarded = false) {
    const cmd = (command || "").trim();
    if (!cmd) return;
    if (cmd.toLowerCase() === "clear" || cmd.toLowerCase() === "cls") {
      state.terminalLines = [{ kind: "META", text: "Buffer cleared." }];
      renderTerminal();
      return;
    }
    const endpoint = state.shellHost === "local" ? "/desktop/shell/local" : "/proxy/api/v1/shell/exec";
    const payload = state.shellHost === "local"
      ? { command: cmd, allow_guarded: allowGuarded }
      : { workspace_id: state.config.workspace_id, command: cmd, runner: state.config.runner, allow_guarded: allowGuarded };

    try {
      const res = await api(endpoint, { method: "POST", body: JSON.stringify(payload), allowError: true });
      if (res.status === 403 && res.data.blocked) {
        openModal(
          "Command Guard Blocked",
          res.data.reason || "This command requires explicit confirmation.",
          cmd,
          "Allow Once",
          () => runShell(cmd, true)
        );
        return;
      }
      if (!res.ok) throw new Error(res.data.error || `HTTP ${res.status}`);
      state.terminalLines.push({ kind: "COMMAND", text: `${state.shellHost === "local" ? "PS>" : "$"} ${cmd}` });
      (res.data.lines || []).forEach((ln) => state.terminalLines.push(ln));
      renderTerminal();
    } catch (e) {
      state.terminalLines.push({ kind: "ERROR", text: `Error: ${e.message}` });
      renderTerminal();
    }
  }

  async function resolveApproval(id, approve) {
    try {
      const { data } = await api(`/proxy/api/v1/approvals/${id}/resolve`, {
        method: "POST",
        body: JSON.stringify({ approve }),
      });
      const target = state.approvals.find((g) => g.id === id);
      if (target) {
        target.status = data.status || (approve ? "APPROVED" : "REJECTED");
        if (data.pr_url) target.prUrl = data.pr_url;
      }
      renderApprovals();
      toast(data.pr_url ? `Opened PR #${data.pr_number}!` : `${approve ? "Approved" : "Rejected"} ${id}`);
    } catch (e) {
      toast(`Approval failed: ${e.message}`, 5000);
    }
  }

  async function sendCommand() {
    const input = $("command-input");
    const prompt = input.value.trim();
    if (!prompt) return;
    input.value = "";
    const chosenModel = $("model-select").value || state.selectedModel || null;

    if (state.chatMode === "local") {
      const now = new Date().toTimeString().slice(0, 5);
      state.localChat.push({ id: `lu-${Date.now()}`, isUser: true, senderLabel: "You", text: prompt, timestamp: now, via: state._viaVoice ? "Voice" : "PC" });
      state._viaVoice = false;
      renderChat();
      try {
        const history = state.localChat.map((m) => ({ role: m.isUser ? "user" : "assistant", content: m.text }));
        const { data } = await api("/desktop/ollama/chat", {
          method: "POST",
          body: JSON.stringify({ model: chosenModel || "qwen2.5-coder:7b-16k", messages: history }),
        });
        state.localChat.push({
          id: `la-${Date.now()}`,
          isUser: false,
          senderLabel: `Local Ollama (${data.model || chosenModel || "default"})`,
          text: data.reply || "(empty response)",
          timestamp: new Date().toTimeString().slice(0, 5),
          badge: `${data.latency_ms} ms`,
          badgePositive: true,
        });
        renderChat();
      } catch (e) {
        toast(`Local PC Ollama error: ${e.message}`, 5000);
      }
      return;
    }

    const repo = $("repo-select").value || null;
    try {
      const { data } = await api("/proxy/api/v1/runs", {
        method: "POST",
        body: JSON.stringify({
          workspace_id: state.config.workspace_id,
          prompt,
          via: state._viaVoice ? "Voice" : "Desktop",
          runner: state.config.runner,
          repo_full_name: repo,
          model_override: chosenModel,
        }),
      });
      state._viaVoice = false;
      toast(`Dispatched ${data.run_id} (${chosenModel || data.runner})`);
    } catch (e) {
      toast(`Failed to send command: ${e.message}`, 5000);
    }
  }

  // FTPS
  function ftpCreds() {
    return {
      host: $("ftp-host").value.trim(),
      port: Number($("ftp-port").value || 21),
      username: $("ftp-user").value.trim(),
      password: $("ftp-pass").value,
      use_tls: $("ftp-tls").checked,
    };
  }

  async function ftpList(path) {
    try {
      const creds = ftpCreds();
      const { data } = await api("/proxy/api/v1/ftp/list", {
        method: "POST",
        body: JSON.stringify({ ...creds, path }),
      });
      state.ftpConnected = true;
      state.ftpPath = path;
      $("ftp-path").textContent = path;
      $("ftp-browser").classList.remove("hidden");
      $("btn-ftp-disconnect").classList.remove("hidden");
      // Save non-password FTP prefs
      state.config.ftp_host = creds.host;
      state.config.ftp_port = String(creds.port);
      state.config.ftp_user = creds.username;
      state.config.ftp_pass = creds.password;
      state.config.ftp_tls = creds.use_tls;
      await api("/desktop/config", { method: "POST", body: JSON.stringify(state.config) });

      const list = $("ftp-entries");
      list.innerHTML = "";
      (data.entries || []).forEach((e) => {
        const row = document.createElement("div");
        row.className = "ftp-row";
        row.innerHTML = `<span>${e.isDir ? "📁" : "📄"}</span><span class="ftp-name">${esc(e.name)}</span><span class="muted tiny">${e.isDir ? "dir" : `${e.size} B`}</span>`;
        row.querySelector(".ftp-name").onclick = () => (e.isDir ? ftpList(e.path) : ftpOpen(e.path));
        const ren = document.createElement("button");
        ren.className = "btn-subtle";
        ren.textContent = "Rename";
        ren.onclick = async () => {
          const next = window.prompt("New name:", e.name);
          if (!next) return;
          const parent = e.path.replace(/\/[^/]+$/, "") || "";
          await api("/proxy/api/v1/ftp/rename", { method: "POST", body: JSON.stringify({ ...creds, from: e.path, to: `${parent}/${next}` }) });
          ftpList(state.ftpPath);
        };
        const del = document.createElement("button");
        del.className = "btn-danger";
        del.textContent = "Delete";
        del.onclick = () => openModal("Delete Remote Item", `Delete ${e.path}?`, e.path, "Delete", async () => {
          await api("/proxy/api/v1/ftp/delete", { method: "POST", body: JSON.stringify({ ...creds, path: e.path, is_dir: e.isDir }) });
          ftpList(state.ftpPath);
        });
        row.appendChild(ren);
        row.appendChild(del);
        list.appendChild(row);
      });
    } catch (e) {
      toast(`FTPS error: ${e.message}`, 5000);
    }
  }

  async function ftpOpen(path) {
    try {
      const { data } = await api("/proxy/api/v1/ftp/read", {
        method: "POST",
        body: JSON.stringify({ ...ftpCreds(), path }),
      });
      if (data.isBinary) { toast("Binary file preview not supported"); return; }
      $("ftp-editor-path").textContent = data.path;
      $("ftp-editor-body").value = data.content || "";
      $("ftp-editor").classList.remove("hidden");
    } catch (e) {
      toast(`FTP read failed: ${e.message}`);
    }
  }

  // WebSocket
  async function connectWS() {
    if (state.ws) { try { state.ws.close(); } catch {} state.ws = null; }
    setConnStatus("connecting", "Connecting…");
    try {
      const { data } = await api("/desktop/ws-url");
      const ws = new WebSocket(data.ws_url);
      state.ws = ws;
      ws.onopen = () => {
        setConnStatus("online", "Live WebSocket");
        ws.send(JSON.stringify({
          command: "subscribe",
          identifier: JSON.stringify({ channel: "CommandChannel", workspace_id: data.workspace_id || "billing-api" }),
        }));
      };
      ws.onmessage = (evt) => handleWSFrame(evt.data);
      ws.onerror = () => setConnStatus("error", "WS Error");
      ws.onclose = () => setConnStatus("offline", "Disconnected");
    } catch (e) {
      setConnStatus("error", "Unreachable");
    }
  }

  function handleWSFrame(raw) {
    let frame;
    try { frame = JSON.parse(raw); } catch { return; }
    if (!frame.message || frame.type === "ping") return;
    const m = frame.message;
    if (m.pipeline) state.pipeline = m.pipeline;
    if (m.event === "run_created" && m.message) {
      if (!state.messages.some((x) => x.id === m.message.id)) state.messages.push(m.message);
    } else if (m.event === "message_upserted" || m.event === "run_completed") {
      const msgObj = {
        id: m.message_id || `orch-${m.run_id}`,
        isUser: false,
        senderLabel: m.sender_label || "Orchestrator",
        text: m.text || "",
        timestamp: m.timestamp || "",
        badge: m.badge,
        badgePositive: m.badge_positive !== false,
        steps: m.steps || [],
        approvalId: m.approval_id,
        linkAction: m.link_label ? { label: m.link_label, reviewTab: m.link_review_tab, externalUrl: m.external_url || null } : null,
      };
      const idx = state.messages.findIndex((x) => x.id === msgObj.id);
      if (idx >= 0) state.messages[idx] = msgObj; else state.messages.push(msgObj);
      if (Array.isArray(m.diffs) && m.diffs.length) { state.diffs = m.diffs; state.activeDiffId = m.diffs[0].id; }
      if (m.approval_gate && m.approval_gate.id) {
        const gIdx = state.approvals.findIndex((g) => g.id === m.approval_gate.id);
        if (gIdx >= 0) state.approvals[gIdx] = m.approval_gate; else state.approvals.unshift(m.approval_gate);
        if (!state.seenGates.has(m.approval_gate.id)) {
          state.seenGates.add(m.approval_gate.id);
          notifyDesktop(`Forge Approval Gate (${m.approval_gate.risk})`, m.approval_gate.title);
        }
      } else if (m.event === "run_completed") {
        notifyDesktop("Forge Run Completed", msgObj.text);
      }
    } else if (m.event === "approval_resolved") {
      const g = state.approvals.find((x) => x.id === m.approval_id);
      if (g) {
        g.status = (m.status || "PENDING").toUpperCase();
        if (m.pr_url) g.prUrl = m.pr_url;
      }
    } else if (m.event === "workspace_created" && m.workspace && m.workspace.id) {
      const idx = state.workspaces.findIndex((w) => w.id === m.workspace.id);
      if (idx >= 0) state.workspaces[idx] = m.workspace; else state.workspaces.unshift(m.workspace);
      toast(`Workspace ready: ${m.workspace.org}/${m.workspace.name}`);
    } else if (m.event === "run_failed") {
      notifyDesktop("Forge Run Failed", m.error || "Unknown error");
      toast(`Run failed: ${m.error || "error"}`, 5000);
    }
    renderAll();
  }

  function mergeModels(list) {
    if (!Array.isArray(list) || !list.length) return;
    const set = new Set([...state.availableModels, ...list]);
    state.availableModels = Array.from(set);
    renderModelDropdown();
  }

  async function refreshModelsFromBackend() {
    try {
      const { data } = await api("/proxy/api/v1/ping?runner=local");
      mergeModels(data.available_models || []);
    } catch {}
  }

  async function fetchState() {
    try {
      const { data } = await api("/proxy/api/v1/state");
      state.workspaces = data.workspaces || [];
      state.agents = data.agents || [];
      state.approvals = data.approvals || [];
      state.policies = data.policies || [];
      state.messages = data.messages || [];
      state.diffNotes = data.diff_notes || {};
      if (Array.isArray(data.diffs) && data.diffs.length) state.diffs = data.diffs;
      state.approvals.forEach((g) => state.seenGates.add(g.id));
      renderAll();
      refreshModelsFromBackend();
      toast("Synced with Forge server");
    } catch (e) {
      toast(`Sync failed: ${e.message}. Check URL & API token in Infra.`, 5000);
    }
  }

  async function probePCOllama() {
    const { data } = await api("/desktop/ollama");
    const box = $("pc-ollama-models");
    box.innerHTML = "";
    if (!data.reachable) {
      $("ping-results").textContent = `This PC Ollama (127.0.0.1:11434) unreachable (${data.error || "not running"})`;
      return;
    }
    mergeModels(data.models || []);
    $("ping-results").textContent = `This PC Ollama online (${data.latency_ms} ms) — ${(data.models || []).length} models installed`;
    (data.models || []).forEach((m) => {
      const chip = document.createElement("span");
      chip.className = "qchip";
      chip.textContent = m;
      chip.onclick = () => { state.selectedModel = m; renderModelDropdown(); toast(`Selected model: ${m}`); };
      box.appendChild(chip);
    });
  }

  function startVoice() {
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SR) { toast("Voice dictation unavailable in this webview"); return; }
    const rec = new SR();
    rec.lang = navigator.language || "en-US";
    rec.interimResults = true;
    $("voice-status").textContent = "Listening…";
    rec.onresult = (e) => {
      const txt = Array.from(e.results).map((r) => r[0].transcript).join("");
      $("command-input").value = txt;
      state._viaVoice = true;
    };
    rec.onend = () => { $("voice-status").textContent = ""; };
    rec.onerror = (e) => { $("voice-status").textContent = `Mic error: ${e.error}`; };
    rec.start();
  }

  function esc(str) {
    return String(str ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  function bindEvents() {
    document.querySelectorAll(".nav-item").forEach((b) => b.onclick = () => switchTab(b.dataset.tab));
    document.querySelectorAll(".subtab").forEach((b) => b.onclick = () => switchReviewSubtab(b.dataset.subtab));
    $("btn-refresh-state").onclick = fetchState;
    $("workspace-select").onchange = async (e) => {
      state.config.workspace_id = e.target.value;
      await api("/desktop/config", { method: "POST", body: JSON.stringify(state.config) });
      renderAll();
    };
    $("btn-new-project").onclick = () => $("scaffold-overlay").classList.remove("hidden");
    $("scaf-cancel").onclick = () => $("scaffold-overlay").classList.add("hidden");
    $("revise-cancel").onclick = () => $("revise-overlay").classList.add("hidden");
    document.querySelectorAll("[data-revise-hint]").forEach((chip) => {
      chip.onclick = () => { $("revise-feedback").value = chip.dataset.reviseHint; };
    });
    $("revise-send").onclick = async () => {
      const gateId = state._reviseGateId;
      const feedback = $("revise-feedback").value.trim();
      if (!gateId || !feedback) { toast("Enter revision feedback"); return; }
      try {
        const chosenModel = $("model-select").value || state.selectedModel || undefined;
        await api(`/proxy/api/v1/approvals/${encodeURIComponent(gateId)}/revise`, {
          method: "POST",
          body: JSON.stringify({ feedback, model_override: chosenModel }),
        });
        $("revise-overlay").classList.add("hidden");
        toast("Revision queued on existing branch…");
        switchTab("command");
      } catch (e) {
        toast(`Revise failed: ${e.message}`, 5000);
      }
    };
    $("scaf-create").onclick = async () => {
      const btn = $("scaf-create");
      const prompt = $("scaf-prompt").value.trim();
      const template = $("scaf-template").value;
      const name = $("scaf-name").value.trim();
      const isPrivate = $("scaf-private").checked;
      if (!prompt && !name) { toast("Enter a repo name or prompt"); return; }
      btn.disabled = true;
      btn.textContent = "Scaffolding…";
      try {
        const { data } = await api("/proxy/api/v1/projects/scaffold", {
          method: "POST",
          body: JSON.stringify({
            prompt: prompt || undefined,
            template,
            name: name || undefined,
            private: isPrivate,
          }),
        });
        if (data.workspace && data.workspace.id) {
          const idx = state.workspaces.findIndex((w) => w.id === data.workspace.id);
          if (idx >= 0) state.workspaces[idx] = data.workspace; else state.workspaces.unshift(data.workspace);
          state.config.workspace_id = data.workspace.id;
          await api("/desktop/config", { method: "POST", body: JSON.stringify(state.config) });
        }
        $("scaffold-overlay").classList.add("hidden");
        $("scaf-prompt").value = "";
        $("scaf-name").value = "";
        renderAll();
        if (data.repo && data.repo.full_name) $("repo-select").value = data.repo.full_name;
        toast(`Created ${data.repo?.full_name || "repo"} (${data.files_created} files)`);
        await fetchState();
      } catch (e) {
        toast(`Scaffold failed: ${e.message}`, 6000);
      } finally {
        btn.disabled = false;
        btn.textContent = "Create & Push Repo";
      }
    };
    $("cmd-mode-agent").onclick = () => {
      state.chatMode = "agent";
      $("cmd-mode-agent").classList.add("active");
      $("cmd-mode-local").classList.remove("active");
      $("command-input").placeholder = "Instruct Forge (e.g. Add a health badge to README.md)...";
      renderChat();
    };
    $("cmd-mode-local").onclick = () => {
      state.chatMode = "local";
      $("cmd-mode-local").classList.add("active");
      $("cmd-mode-agent").classList.remove("active");
      $("command-input").placeholder = "Chat directly with this PC's Ollama (no VPS needed)...";
      probePCOllama();
      renderChat();
    };
    $("model-select").onchange = (e) => { state.selectedModel = e.target.value; };
    $("btn-send").onclick = sendCommand;
    $("command-input").addEventListener("keydown", (e) => {
      if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); sendCommand(); }
    });
    $("btn-voice").onclick = startVoice;
    $("btn-command-clear").onclick = () => {
      if (state.chatMode === "local") {
        state.localChat = [];
        toast("Local chat cleared");
      } else {
        state.messages = [];
        state.pipeline = [];
        renderPipeline();
        toast("Command feed cleared (click Sync to reload)");
      }
      $("command-input").value = "";
      renderChat();
    };
    $("btn-review-clear").onclick = () => {
      const activeSub = document.querySelector(".subtab.active")?.dataset.subtab || "diffs";
      if (activeSub === "diffs") {
        state.diffs = [];
        state.activeDiffId = null;
        state.diffNotes = {};
        $("diff-note-input").value = "";
        renderDiffs();
        toast("Diffs view cleared (click Sync to reload)");
      } else if (activeSub === "approvals") {
        state.approvals = [];
        renderApprovals();
        toast("Approvals view cleared (click Sync to reload)");
      } else {
        state.activeRepo = null;
        $("repo-detail").innerHTML = `<div class="muted">Select a repository to inspect files, commits, and open PRs.</div>`;
        renderGitHubRepos();
        toast("Repo view cleared");
      }
    };
    $("btn-agents-clear").onclick = () => {
      state.agents = [];
      renderAgents();
      toast("Agents view cleared (click Sync to reload)");
    };
    $("btn-runner-toggle").onclick = async () => {
      state.config.runner = state.config.runner === "local" ? "vps" : "local";
      await api("/desktop/config", { method: "POST", body: JSON.stringify(state.config) });
      renderAll();
      toast(`Runner switched to ${state.config.runner}`);
    };
    $("btn-quit").onclick = async () => {
      await api("/desktop/quit", { method: "POST" });
      window.close();
    };
    $("btn-add-note").onclick = async () => {
      const body = $("diff-note-input").value.trim();
      if (!body || !state.activeDiffId) return;
      await api(`/proxy/api/v1/diffs/${encodeURIComponent(state.activeDiffId)}/notes`, { method: "POST", body: JSON.stringify({ body }) });
      state.diffNotes[state.activeDiffId] = [...(state.diffNotes[state.activeDiffId] || []), body];
      $("diff-note-input").value = "";
      renderDiffs();
    };
    $("host-vps").onclick = () => { state.shellHost = "vps"; $("host-vps").classList.add("active"); $("host-local").classList.remove("active"); renderShellQuick(); };
    $("host-local").onclick = () => { state.shellHost = "local"; $("host-local").classList.add("active"); $("host-vps").classList.remove("active"); renderShellQuick(); };
    $("btn-shell-clear").onclick = () => {
      $("shell-input").value = "";
      state.terminalLines = [{ kind: "META", text: "Buffer cleared." }];
      renderTerminal();
    };
    $("btn-shell-run").onclick = () => { const v = $("shell-input").value; $("shell-input").value = ""; runShell(v); };
    $("shell-input").addEventListener("keydown", (e) => { if (e.key === "Enter") { const v = $("shell-input").value; $("shell-input").value = ""; runShell(v); } });

    $("btn-ftp-connect").onclick = () => ftpList("/");
    $("btn-ftp-disconnect").onclick = () => { state.ftpConnected = false; $("ftp-browser").classList.add("hidden"); $("btn-ftp-disconnect").classList.add("hidden"); $("ftp-editor").classList.add("hidden"); };
    $("btn-ftp-clear").onclick = () => {
      state.ftpConnected = false;
      state.ftpPath = "/";
      $("ftp-host").value = "";
      $("ftp-port").value = "21";
      $("ftp-user").value = "";
      $("ftp-pass").value = "";
      $("ftp-tls").checked = true;
      $("ftp-entries").innerHTML = "";
      $("ftp-editor-body").value = "";
      $("ftp-browser").classList.add("hidden");
      $("btn-ftp-disconnect").classList.add("hidden");
      $("ftp-editor").classList.add("hidden");
      toast("FTPS fields and view cleared");
    };
    $("btn-ftp-editor-clear").onclick = () => {
      $("ftp-editor-body").value = "";
      toast("Editor cleared");
    };
    $("btn-ftp-refresh").onclick = () => ftpList(state.ftpPath);
    $("btn-ftp-up").onclick = () => ftpList(state.ftpPath.replace(/\/[^/]+\/?$/, "") || "/");
    $("btn-ftp-mkdir").onclick = async () => {
      const name = window.prompt("Folder name:");
      if (!name) return;
      const p = `${state.ftpPath.replace(/\/$/, "")}/${name}`;
      await api("/proxy/api/v1/ftp/mkdir", { method: "POST", body: JSON.stringify({ ...ftpCreds(), path: p }) });
      ftpList(state.ftpPath);
    };
    $("btn-ftp-newfile").onclick = () => {
      const name = window.prompt("New filename:");
      if (!name) return;
      $("ftp-editor-path").textContent = `${state.ftpPath.replace(/\/$/, "")}/${name}`;
      $("ftp-editor-body").value = "";
      $("ftp-editor").classList.remove("hidden");
    };
    $("btn-ftp-save").onclick = async () => {
      const path = $("ftp-editor-path").textContent;
      const content = $("ftp-editor-body").value;
      await api("/proxy/api/v1/ftp/upload", { method: "POST", body: JSON.stringify({ ...ftpCreds(), path, content }) });
      toast(`Saved ${path}`);
      ftpList(state.ftpPath);
    };
    $("btn-ftp-close-editor").onclick = () => $("ftp-editor").classList.add("hidden");
    $("ftp-file-input").onchange = async (e) => {
      const file = e.target.files && e.target.files[0];
      if (!file) return;
      const buf = await file.arrayBuffer();
      let bin = "";
      new Uint8Array(buf).forEach((b) => { bin += String.fromCharCode(b); });
      const b64 = btoa(bin);
      const path = `${state.ftpPath.replace(/\/$/, "")}/${file.name}`;
      await api("/proxy/api/v1/ftp/upload", { method: "POST", body: JSON.stringify({ ...ftpCreds(), path, content_base64: b64 }) });
      toast(`Uploaded ${file.name}`);
      e.target.value = "";
      ftpList(state.ftpPath);
    };

    $("btn-save-connect").onclick = async () => {
      state.config.backend_url = $("cfg-url").value.trim();
      state.config.api_token = $("cfg-token").value.trim();
      await api("/desktop/config", { method: "POST", body: JSON.stringify(state.config) });
      await fetchState();
      await connectWS();
    };
    $("btn-enable-notif").onclick = async () => {
      if (!("Notification" in window)) { toast("Notifications unavailable"); return; }
      const p = await Notification.requestPermission();
      toast(`Desktop notifications: ${p}`);
    };
    $("btn-infra-clear").onclick = () => {
      $("cfg-url").value = "";
      $("cfg-token").value = "";
      toast("Connection fields cleared (not saved yet)");
    };
    $("chk-autostart").onchange = async (e) => {
      try {
        const { data } = await api("/desktop/autostart", {
          method: "POST",
          body: JSON.stringify({ enabled: e.target.checked }),
        });
        e.target.checked = !!data.enabled;
        toast(data.enabled ? "Forge will start minimized in tray on Windows login" : "Removed from Windows startup");
      } catch (err) {
        toast(`Startup toggle failed: ${err.message}`);
        e.target.checked = !e.target.checked;
      }
    };
    $("btn-ping-vps").onclick = async () => {
      const { data } = await api("/proxy/api/v1/ping?runner=vps");
      $("ping-results").textContent = `VPS runner: ${data.model || "ok"} (${data.latency_ms} ms)`;
    };
    $("btn-ping-local").onclick = async () => {
      const { data } = await api("/proxy/api/v1/ping?runner=local");
      $("ping-results").textContent = `Remote Ollama: ${data.model || "ollama"} · reachable=${data.reachable} (${data.latency_ms} ms)`;
    };
    $("btn-probe-pc-ollama").onclick = probePCOllama;
    $("btn-ping-clear").onclick = () => {
      $("ping-results").textContent = "No health checks run yet.";
      $("pc-ollama-models").innerHTML = "";
      toast("Health check results cleared");
    };

    $("modal-cancel").onclick = closeModal;
    $("modal-confirm").onclick = () => { const cb = state.modalCallback; closeModal(); if (cb) cb(); };
  }

  async function init() {
    bindEvents();
    const { data: cfg } = await api("/desktop/config");
    state.config = cfg;
    $("cfg-url").value = cfg.backend_url || "https://forge.therealbonz.com";
    $("cfg-token").value = cfg.api_token || "";
    $("ftp-host").value = cfg.ftp_host || "forge.therealbonz.com";
    $("ftp-port").value = cfg.ftp_port || "21";
    $("ftp-user").value = cfg.ftp_user || "forgeftp";
    $("ftp-pass").value = cfg.ftp_pass || "";
    $("ftp-tls").checked = cfg.ftp_tls !== false;
    const { data: info } = await api("/desktop/info");
    $("cfg-path").textContent = `Config saved at: ${info.cfg_path} (${info.os}/${info.arch})`;
    try {
      const { data: auto } = await api("/desktop/autostart");
      $("chk-autostart").checked = !!auto.enabled;
      if (!auto.supported) $("chk-autostart").disabled = true;
    } catch {}
    renderAll();
    if (cfg.api_token) {
      await fetchState();
      await connectWS();
    } else {
      switchTab("infra");
      toast("Paste your FORGE_API_TOKEN and click Save & Connect", 5000);
    }
  }

  init().catch((e) => toast(`Init error: ${e.message}`, 6000));
})();
