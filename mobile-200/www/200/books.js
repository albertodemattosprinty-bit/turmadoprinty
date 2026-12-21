(function initProject200Books() {
  const TOKEN_KEY = "turma_do_printy_token";
  const byId = (id) => document.getElementById(id);
  const state = { books: [], loading: false, pollTimer: 0, literaryStyle: "Romance", isAdmin: false, booksView: "home", activeBookCategory: "", bookSearch: "", selectedBookCategories: [], coverEditorBook: null, bible: null, bibleLoading: null, bibleBook: 0, bibleChapter: 0, bibleVerse: 0, bibleVersions: new Map(), bibleVersionLoading: new Map(), bibleGeneratingKey: "", bibleCompletingKey: "", activeChunk: 0, reading: null, pendingBlocks: [], savingBlocks: [], readingSavePromise: null, pendingReadingPosition: null, readingPositionTimer: 0, readingPositionPromise: null, readingFeedbackTimer: 0, readingRhythmInterval: 0, readingRhythmTimer: 0, readingBlocksSinceFeedback: 0, queuedBlockKeys: new Set(), currentChunks: [], currentContext: null, chunkStartedAt: 0, readerTouch: null, offlineCoverUrls: new Map(), planStep: 0, planStartedAt: 0, planLetters: 0, plan: { lettersPerSecond: 14.7, durationMonths: 12, durationDays: 0, repeatDays: [0,1,2,3,4,5,6], scheduleConfig: null, scheduleLabel: "Todos os dias" } };
  const BIBLE_TOTAL_CHARACTERS = 3809122;
  const BIBLE_TOTAL_CHAPTERS = 1189;
  const READING_CHARACTERS_PER_SECOND = 25;
  const OFFLINE_CACHE_NAME = "project200-books-v1";
  const OFFLINE_INDEX_KEY = "project_200_offline_books_v1";
  const LOCAL_READING_POSITIONS_KEY = "project_200_reading_positions_v1";
  const COVER_STYLES = ["Editorial cinematográfica", "Minimalista premium", "Ilustração 3D", "Aquarela artística", "Fantasia épica", "Fotográfica realista", "Vintage clássica", "Anime contemporâneo", "Infantil colorida", "Sombria e misteriosa"];
  const BOOK_CATEGORIES = ["Desenvolvimento pessoal", "Saúde", "Negócios", "Hábitos", "Produtividade", "Finanças", "Psicologia"];
  const BOOK_CATEGORY_ICONS = {
    "Desenvolvimento pessoal": '<path d="M8 16c2 2 4 3 4 3C20 13 22 7 21 3c-4-1-10 1-16 9l3 4Zm-3-4-3 1 2-5 5-2M12 19l-1 3 5-2 2-5M8 19c-1 3-5 3-5 3s0-4 3-5"/>',
    "Saúde": '<path d="M12 21 3 12a5.5 5.5 0 0 1 9-6 5.5 5.5 0 0 1 9 6zM3 12h5l2-4 3 8 2-4h6"/>',
    "Negócios": '<rect x="2" y="7" width="20" height="15" rx="2"/><path d="M8 7V4a1 1 0 0 1 1-1h6a1 1 0 0 1 1 1v3M2 12c6 3 14 3 20 0"/>',
    "Hábitos": '<rect x="3" y="4" width="18" height="18" rx="2"/><path d="M7 2v5M17 2v5M3 9h18m-14 6 3 3 7-6"/>',
    "Produtividade": '<circle cx="12" cy="12" r="10"/><circle cx="12" cy="12" r="6"/><circle cx="12" cy="12" r="2"/>',
    "Finanças": '<path d="M3 3v18h18M6 15l5-5 4 3 6-8m-5 0h5v5"/>',
    "Psicologia": '<path d="M12 4a4 4 0 0 0-7 3 4 4 0 0 0-2 7 4 4 0 0 0 3 6 4 4 0 0 0 6-2V4Zm0 0a4 4 0 0 1 7 3 4 4 0 0 1 2 7 4 4 0 0 1-3 6 4 4 0 0 1-6-2M5 7c0 2 1 3 3 3m-5 4c2-1 4 0 5 2m11-9c0 2-1 3-3 3m5 4c-2-1-4 0-5 2"/>'
  };

  function getToken() {
    try {
      const local = String(window.localStorage.getItem(TOKEN_KEY) || "").trim();
      if (local) return local;
    } catch {}
    try {
      const match = document.cookie.match(/(?:^|; )turma_do_printy_token=([^;]+)/);
      return match ? decodeURIComponent(match[1]) : "";
    } catch { return ""; }
  }

  function apiOrigin() {
    const configured = document.querySelector('meta[name="tdp-api-base-url"]')?.getAttribute("content")?.trim()
      || (typeof window.__TDP_API_BASE_URL__ === "string" ? window.__TDP_API_BASE_URL__.trim() : "");
    if (configured) return configured.replace(/\/+$/, "");
    const capacitor = window.Capacitor;
    const platform = typeof capacitor?.getPlatform === "function" ? capacitor.getPlatform() : "web";
    const native = typeof capacitor?.isNativePlatform === "function" ? capacitor.isNativePlatform() : ["android", "ios"].includes(platform);
    return native ? "https://www.turmadoprinty.com.br" : "";
  }

  async function apiFetch(path, options = {}) {
    const headers = { ...(options.headers || {}) };
    const token = getToken();
    if (token) headers.Authorization = `Bearer ${token}`;
    if (options.body && !headers["Content-Type"]) headers["Content-Type"] = "application/json";
    const response = await fetch(`${apiOrigin()}${path}`, { ...options, headers });
    const payload = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(payload?.error || "Não foi possível acessar Livros.");
    return payload;
  }

  function offlineRequest(kind, id = "default") {
    return new Request(`https://offline.project200.local/${encodeURIComponent(kind)}/${encodeURIComponent(String(id || "default"))}`);
  }

  function readOfflineIndex() {
    try {
      const parsed = JSON.parse(window.localStorage.getItem(OFFLINE_INDEX_KEY) || "[]");
      return Array.isArray(parsed) ? parsed.filter((item) => item && (item.type === "book" || item.type === "bible")) : [];
    } catch { return []; }
  }

  function writeOfflineIndex(items) {
    window.localStorage.setItem(OFFLINE_INDEX_KEY, JSON.stringify(items));
  }

  function upsertOfflineIndex(entry) {
    const items = readOfflineIndex().filter((item) => !(item.type === entry.type && String(item.id || "") === String(entry.id || "")));
    items.push(entry);
    writeOfflineIndex(items);
  }

  function isOfflineDownloaded(type, id = "default") {
    return readOfflineIndex().some((item) => item.type === type && String(item.id || "") === String(id || ""));
  }

  function offlineBooks() {
    return readOfflineIndex().filter((item) => item.type === "book").map((item) => ({ ...item.book, offlineDownloaded: true }));
  }

  async function putOfflineResponse(kind, id, response) {
    if (!("caches" in window)) throw new Error("O armazenamento offline não está disponível neste aparelho.");
    const cache = await caches.open(OFFLINE_CACHE_NAME);
    await cache.put(offlineRequest(kind, id), response);
  }

  async function getOfflineResponse(kind, id) {
    if (!("caches" in window)) return null;
    const cache = await caches.open(OFFLINE_CACHE_NAME);
    return cache.match(offlineRequest(kind, id));
  }

  async function putOfflineJson(kind, id, payload) {
    await putOfflineResponse(kind, id, new Response(JSON.stringify(payload), { headers: { "Content-Type": "application/json; charset=utf-8" } }));
  }

  async function getOfflineJson(kind, id) {
    const response = await getOfflineResponse(kind, id);
    return response ? response.json().catch(() => null) : null;
  }

  function readLocalReadingPositions() {
    try {
      const parsed = JSON.parse(window.localStorage.getItem(LOCAL_READING_POSITIONS_KEY) || "{}");
      return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : {};
    } catch { return {}; }
  }

  function saveLocalBookPosition(bookKey, chunkIndex) {
    const positions = readLocalReadingPositions();
    positions[String(bookKey)] = Math.max(0, Math.trunc(Number(chunkIndex || 0)));
    try { window.localStorage.setItem(LOCAL_READING_POSITIONS_KEY, JSON.stringify(positions)); } catch {}
  }

  function getBookResumePosition(bookKey, chunkCount) {
    const serverPosition = (Array.isArray(state.reading?.positions) ? state.reading.positions : [])
      .find((position) => position?.readingType === "book" && String(position?.bookKey) === String(bookKey));
    const localPosition = Number(readLocalReadingPositions()[String(bookKey)] || 0);
    return Math.max(0, Math.min(Math.max(0, chunkCount - 1), Math.max(localPosition, Number(serverPosition?.chunkIndex || 0))));
  }

  async function flushReadingPosition({ force = false } = {}) {
    if (state.readingPositionPromise) {
      const current = await state.readingPositionPromise;
      if (force && state.pendingReadingPosition) return flushReadingPosition({ force: true });
      return current;
    }
    if (!state.pendingReadingPosition || (!force && state.readingPositionTimer)) return null;
    window.clearTimeout(state.readingPositionTimer);
    state.readingPositionTimer = 0;
    const position = state.pendingReadingPosition;
    state.pendingReadingPosition = null;
    const saving = apiFetch("/api/200/reading/position", { method: "PUT", keepalive: true, body: JSON.stringify(position) })
      .then((payload) => {
        const saved = payload?.position;
        if (saved) {
          const positions = (Array.isArray(state.reading?.positions) ? state.reading.positions : []).filter((item) => !(item.readingType === saved.readingType && String(item.bookKey) === String(saved.bookKey) && Number(item.chapterNumber || 0) === Number(saved.chapterNumber || 0)));
          state.reading = { ...(state.reading || {}), positions: [saved, ...positions] };
        }
        return saved || null;
      })
      .catch(() => {
        if (!state.pendingReadingPosition || Number(state.pendingReadingPosition.chunkIndex || 0) < Number(position.chunkIndex || 0)) state.pendingReadingPosition = position;
        return null;
      })
      .finally(() => {
        state.readingPositionPromise = null;
        if (state.pendingReadingPosition) {
          state.readingPositionTimer = window.setTimeout(() => { state.readingPositionTimer = 0; void flushReadingPosition(); }, 900);
        }
      });
    state.readingPositionPromise = saving;
    return saving;
  }

  function queueBookReadingPosition(bookKey, chunkIndex) {
    const next = Math.max(0, Math.trunc(Number(chunkIndex || 0)));
    saveLocalBookPosition(bookKey, next);
    if (!getToken()) return;
    if (!state.pendingReadingPosition || String(state.pendingReadingPosition.bookKey) !== String(bookKey) || next >= Number(state.pendingReadingPosition.chunkIndex || 0)) {
      state.pendingReadingPosition = { readingType: "book", bookKey: String(bookKey), chapterNumber: 0, chunkIndex: next };
    }
    window.clearTimeout(state.readingPositionTimer);
    state.readingPositionTimer = window.setTimeout(() => { state.readingPositionTimer = 0; void flushReadingPosition(); }, 900);
  }

  function escapeHtml(value) {
    return String(value || "").replace(/[&<>"]/g, (char) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[char]);
  }

  function bookCoverMarkup(book, className = "book-card-cover") {
    const image = book?.coverImageUrl ? `<img src="${escapeHtml(book.coverImageUrl)}" data-offline-cover-id="${escapeHtml(book.id)}" alt="" loading="lazy" />` : '<span class="book-cover-fallback" aria-hidden="true"></span>';
    return `<span class="${className} book-cover-composed">${image}</span>`;
  }

  function downloadIconMarkup(downloaded) {
    return downloaded
      ? '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m5 12 4 4L19 6" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/></svg>'
      : '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3v12m0 0 5-5m-5 5-5-5M5 20h14" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/></svg>';
  }

  async function hydrateOfflineCoverImages() {
    const images = [...document.querySelectorAll("[data-offline-cover-id]")];
    await Promise.all(images.map(async (image) => {
      const id = String(image.dataset.offlineCoverId || "");
      if (!id || !isOfflineDownloaded("book", id)) return;
      if (state.offlineCoverUrls.has(id)) { image.src = state.offlineCoverUrls.get(id); return; }
      const response = await getOfflineResponse("book-cover", id);
      if (!response) return;
      const blob = await response.blob().catch(() => null);
      if (!blob?.size) return;
      const url = URL.createObjectURL(blob);
      state.offlineCoverUrls.set(id, url);
      image.src = url;
    }));
  }

  function readingWithQueuedBlocks() {
    const confirmed = state.reading || {};
    const queued = [...state.savingBlocks, ...state.pendingBlocks];
    const queuedCharacters = queued.reduce((total, block) => total + Math.max(0, Number(block?.characters || 0)), 0);
    const queuedBibleCharacters = queued.filter((block) => block?.readingType === "bible").reduce((total, block) => total + Math.max(0, Number(block?.characters || 0)), 0);
    const totalCharacters = Math.max(0, Number(confirmed.totalCharacters || 0)) + queuedCharacters;
    return { ...confirmed, totalCharacters, bibleCharacters: Math.max(0, Number(confirmed.bibleCharacters || 0)) + queuedBibleCharacters, exactPoints: totalCharacters / 50, visiblePoints: Math.floor(totalCharacters / 50) };
  }

  function renderReadingPointsSummary() {
    const summary = byId("booksReadingPointsSummary");
    const reading = readingWithQueuedBlocks();
    if (summary) summary.textContent = `Você tem ${Math.floor(Number(reading.exactPoints || 0))} pontos de leitura totais`;
  }

  function renderBookCategories() {
    const nav = byId("booksCategories");
    if (!nav) return;
    const categories = ["", ...BOOK_CATEGORIES];
    const labels = ["Todas", ...BOOK_CATEGORIES];
    nav.innerHTML = categories.map((category, index) => `<button class="books-category-button${state.activeBookCategory === category ? " is-active" : ""}" type="button" data-books-category="${escapeHtml(category)}" aria-pressed="${state.activeBookCategory === category}"><span class="books-category-icon"><svg viewBox="0 0 24 24" aria-hidden="true">${category ? BOOK_CATEGORY_ICONS[category] : '<path d="M4 5.5c3.4-.8 6-.2 8 1.3 2-1.5 4.6-2.1 8-1.3v13c-3.4-.8-6-.2-8 1.3-2-1.5-4.6-2.1-8-1.3v-13Z"/><path d="M12 7v12"/>'}</svg></span><span>${escapeHtml(labels[index])}</span></button>`).join("");
  }

  function renderBookCategoryChoices() {
    const choices = byId("bookCategoryChoices");
    if (!choices) return;
    choices.innerHTML = BOOK_CATEGORIES.map((category) => `<label class="book-category-choice"><input type="checkbox" value="${escapeHtml(category)}" ${state.selectedBookCategories.includes(category) ? "checked" : ""}/><span class="book-category-choice-mark" aria-hidden="true">✓</span><span>${escapeHtml(category)}</span></label>`).join("");
  }

  function bookCardMarkup(book) {
    const pending = book.status !== "ready";
    const downloaded = isOfflineDownloaded("book", book.id);
    const categories = Array.isArray(book.categories) ? book.categories : [];
    return `<article class="book-card">
      <button class="book-card-open" type="button" data-book-id="${escapeHtml(book.id)}" aria-label="${escapeHtml(book.title)}, um livro de ${escapeHtml(book.authorName)}" ${pending ? 'data-book-pending="true"' : ""}>${bookCoverMarkup(book, "book-card-cover")}</button>
      ${pending ? "" : `<button class="book-download-button${downloaded ? " is-downloaded" : ""}" type="button" data-download-book-id="${escapeHtml(book.id)}" aria-label="${downloaded ? `${escapeHtml(book.title)} disponível offline` : `Baixar ${escapeHtml(book.title)} para ler offline`}" title="${downloaded ? "Disponível offline" : "Baixar para ler offline"}">${downloadIconMarkup(downloaded)}</button>`}
      <div class="book-card-info"><strong class="book-card-title">${escapeHtml(book.title)}</strong><span class="book-card-author">${escapeHtml(book.authorName)}</span>${categories.length ? `<div class="book-card-categories">${categories.map((category) => `<span>${escapeHtml(category)}</span>`).join("")}</div>` : ""}${pending ? `<span class="book-card-state">${escapeHtml(book.feedback || "Luna está escrevendo...")}</span>` : ""}</div>
    </article>`;
  }

  function renderLibrary() {
    const grid = byId("booksGrid");
    if (!grid) return;
    renderReadingPointsSummary();
    renderBookCategories();
    const hero = document.querySelector(".books-hero");
    const categories = byId("booksCategories");
    const createButton = byId("booksCreateMineButton");
    const heading = byId("booksListHeading");
    const isMineView = state.booksView === "mine";
    if (hero) hero.hidden = state.booksView !== "home";
    if (categories) categories.hidden = isMineView;
    if (createButton) createButton.hidden = !isMineView;
    document.querySelectorAll("[data-books-view]").forEach((button) => button.classList.toggle("is-active", button.dataset.booksView === state.booksView));
    let source = isMineView ? state.books.filter((book) => book.isMine) : state.books.filter((book) => book.status === "ready" || book.isMine);
    if (state.activeBookCategory) source = source.filter((book) => (Array.isArray(book.categories) ? book.categories : []).includes(state.activeBookCategory));
    if (state.bookSearch) {
      const term = state.bookSearch.toLocaleLowerCase("pt-BR");
      source = source.filter((book) => [book.title, book.authorName, ...(book.categories || [])].some((value) => String(value || "").toLocaleLowerCase("pt-BR").includes(term)));
    }
    const headingText = state.bookSearch ? "Resultados da busca" : isMineView ? "Meus livros" : state.activeBookCategory || (state.booksView === "library" ? "Biblioteca geral" : state.booksView === "explore" ? "Explorar livros" : "Destaques da biblioteca");
    if (heading) heading.textContent = headingText;
    const visible = state.booksView === "home" && !state.activeBookCategory && !state.bookSearch ? source.slice(0, 6) : source;
    const emptyMessage = isMineView ? "Seus livros aparecerão aqui. Use Criar livro para começar." : "Nenhum livro encontrado nesta seleção.";
    const showBible = state.booksView === "home" && !state.activeBookCategory && !state.bookSearch;
    const bibleDownloaded = isOfflineDownloaded("bible");
    const bibleCard = showBible ? `<article class="book-card bible-book-card"><button class="book-card-open" type="button" data-open-bible aria-label="Bíblia Sagrada"><span class="book-card-cover bible-book-cover"><span class="bible-book-cross">✦</span><span class="book-card-progress">66 livros</span></span></button><button class="book-download-button${bibleDownloaded ? " is-downloaded" : ""}" type="button" data-download-bible aria-label="${bibleDownloaded ? "Bíblia disponível offline" : "Baixar Bíblia para ler offline"}" title="${bibleDownloaded ? "Disponível offline" : "Baixar para ler offline"}">${downloadIconMarkup(bibleDownloaded)}</button><div class="book-card-info"><strong class="book-card-title">Bíblia Sagrada</strong><span class="book-card-author">Leitura completa</span></div></article>` : "";
    grid.innerHTML = bibleCard + visible.map(bookCardMarkup).join("") || `<div class="books-empty">${emptyMessage}</div>`;
    document.querySelector(".books-points-section")?.toggleAttribute("hidden", isMineView);
    void hydrateOfflineCoverImages();
  }

  async function downloadBook(bookId, button) {
    const book = state.books.find((item) => String(item.id) === String(bookId));
    const status = byId("booksStatus");
    if (!book || book.status !== "ready") { if (status) status.textContent = "Aguarde o livro ficar pronto antes de baixar."; return; }
    if (button) button.disabled = true;
    if (status) status.textContent = `Baixando “${book.title}” para leitura offline...`;
    try {
      const payload = await apiFetch(`/api/200/books/${encodeURIComponent(book.id)}`);
      if (!payload?.book) throw new Error("Livro indisponível para download.");
      await putOfflineJson("book", book.id, payload);
      if (book.coverImageUrl) {
        try {
          const coverResponse = await fetch(book.coverImageUrl);
          if (coverResponse.ok) await putOfflineResponse("book-cover", book.id, coverResponse.clone());
        } catch { /* O conteúdo do livro continua disponível offline sem a arte da capa. */ }
      }
      upsertOfflineIndex({ type: "book", id: book.id, downloadedAt: new Date().toISOString(), book: { ...book, status: "ready", offlineDownloaded: true } });
      renderLibrary();
      if (status) status.textContent = `“${book.title}” já pode ser lido sem internet.`;
    } catch (error) {
      if (status) status.textContent = error instanceof Error ? error.message : "Não foi possível baixar o livro.";
      if (button) button.disabled = false;
    }
  }

  async function downloadBible(button) {
    const status = byId("booksStatus");
    if (button) button.disabled = true;
    if (status) status.textContent = "Baixando a Bíblia para leitura offline...";
    try {
      const response = await fetch(`${apiOrigin()}/200/biblia-sagrada.txt`);
      if (!response.ok) throw new Error("Não foi possível baixar a Bíblia.");
      const buffer = await response.arrayBuffer();
      await putOfflineResponse("bible", "complete", new Response(buffer, { headers: { "Content-Type": "text/plain; charset=iso-8859-1" } }));
      upsertOfflineIndex({ type: "bible", id: "default", downloadedAt: new Date().toISOString() });
      renderLibrary();
      if (status) status.textContent = "A Bíblia já pode ser lida sem internet.";
    } catch (error) {
      if (status) status.textContent = error instanceof Error ? error.message : "Não foi possível baixar a Bíblia.";
      if (button) button.disabled = false;
    }
  }

  async function loadReadingProgress() {
    if (!getToken()) return null;
    try { const payload = await apiFetch("/api/200/reading"); state.reading = payload?.reading || null; renderReadingPointsSummary(); return state.reading; } catch { return null; }
  }

  async function flushReadingBlocks({ force = false } = {}) {
    if (state.readingSavePromise) return state.readingSavePromise;
    if (!getToken() || !state.pendingBlocks.length) return null;
    const blocks = state.pendingBlocks.splice(0, 5);
    state.savingBlocks = blocks;
    let persisted = false;
    const save = (async () => {
    try {
      const payload = await apiFetch("/api/200/reading/blocks", { method: "POST", body: JSON.stringify({ blocks }) });
      state.reading = payload?.reading || state.reading;
      persisted = true;
      window.dispatchEvent(new CustomEvent("project200:reading-updated"));
      return state.reading;
    } catch { state.pendingBlocks.unshift(...blocks); return null; }
    finally {
      state.savingBlocks = [];
      state.readingSavePromise = null;
      renderReadingPointsSummary();
      if (persisted && state.pendingBlocks.length) void flushReadingBlocks();
    }
    })();
    state.readingSavePromise = save;
    return save;
  }

  async function flushAllReadingBlocks() {
    while (state.pendingBlocks.length || state.savingBlocks.length) {
      const saved = await flushReadingBlocks({ force: true });
      if (!saved) return null;
    }
    return state.reading;
  }

  function showPointsUpdate(reading = readingWithQueuedBlocks()) {
    const modal = ensureBooksOverlay("readingPointsOverlay");
    renderReadingPointsSummary();
    modal.innerHTML = `<div class="reading-feedback-card"><span>PONTOS DE LEITURA</span><strong>${Math.floor(Number(reading?.exactPoints || 0))}</strong><p>${Number(reading?.totalCharacters || 0).toLocaleString("pt-BR")} letras lidas</p></div>`;
    modal.hidden = false;
    window.clearTimeout(state.readingFeedbackTimer);
    state.readingFeedbackTimer = window.setTimeout(() => { modal.hidden = true; }, 1000);
  }

  function showBibleChapterCompletion(reading, chapterLabel) {
    const modal = ensureBooksOverlay("readingPointsOverlay");
    renderReadingPointsSummary();
    modal.innerHTML = `<div class="reading-feedback-card bible-chapter-complete"><span>CAPÍTULO CONCLUÍDO</span>${approvedSvgMarkup()}<h2>${escapeHtml(chapterLabel)}</h2><strong>${Math.floor(Number(reading?.exactPoints || 0))}</strong><p>pontos de leitura totais em todos os livros</p></div>`;
    modal.hidden = false;
    window.clearTimeout(state.readingFeedbackTimer);
    return new Promise((resolve) => {
      state.readingFeedbackTimer = window.setTimeout(() => { modal.hidden = true; resolve(); }, 1200);
    });
  }

  function ensureBooksOverlay(id) {
    let overlay = byId(id); if (overlay) return overlay;
    overlay = document.createElement("section"); overlay.id = id; overlay.className = "books-fullscreen-overlay"; overlay.hidden = true; document.body.appendChild(overlay); return overlay;
  }

  function hideRhythmControl() {
    window.clearInterval(state.readingRhythmInterval);
    window.clearTimeout(state.readingRhythmTimer);
    state.readingRhythmInterval = 0;
    state.readingRhythmTimer = 0;
    const modal = byId("readingRhythmOverlay");
    if (modal) modal.hidden = true;
  }

  function showRhythmControl(minimumMs) {
    const modal = ensureBooksOverlay("readingRhythmOverlay");
    modal.classList.add("reading-rhythm-overlay");
    modal.innerHTML = `<div class="reading-feedback-card" role="status" aria-live="polite"><span data-reading-rhythm-label>CONTROLE DE RITMO</span><div class="reading-clock">◷</div><strong data-reading-rhythm-seconds></strong><p data-reading-rhythm-message>Continue lendo este trecho para liberar o próximo.</p><div class="reading-wait-track" aria-hidden="true"><i data-reading-rhythm-progress></i></div></div>`;
    modal.hidden = false;
    window.clearInterval(state.readingRhythmInterval);
    window.clearTimeout(state.readingRhythmTimer);
    state.readingRhythmInterval = 0;
    state.readingRhythmTimer = 0;
    const update = () => {
      const elapsed = Math.max(0, Date.now() - state.chunkStartedAt);
      const remainingMs = Math.max(0, minimumMs - elapsed);
      const progress = Math.max(0, Math.min(100, elapsed * 100 / Math.max(1, minimumMs)));
      const seconds = modal.querySelector("[data-reading-rhythm-seconds]");
      const bar = modal.querySelector("[data-reading-rhythm-progress]");
      if (seconds) seconds.textContent = remainingMs > 0 ? `${Math.max(1, Math.ceil(remainingMs / 1000))}s` : "Agora";
      if (bar) bar.style.width = `${progress}%`;
      if (remainingMs > 0) return;
      window.clearInterval(state.readingRhythmInterval);
      state.readingRhythmInterval = 0;
      const label = modal.querySelector("[data-reading-rhythm-label]");
      const message = modal.querySelector("[data-reading-rhythm-message]");
      if (label) label.textContent = "PRÓXIMO TRECHO LIBERADO";
      if (message) message.textContent = "Pode deslizar para avançar.";
      state.readingRhythmTimer = window.setTimeout(hideRhythmControl, 900);
    };
    update();
    if (!modal.hidden && !state.readingRhythmTimer) state.readingRhythmInterval = window.setInterval(update, 100);
  }

  function getReadingBlockKey(index = state.activeChunk) {
    const context = state.currentContext || {};
    return `${context.type || "book"}:${context.bookKey || "unknown"}:${context.chapterNumber || 0}:${Number(index || 0)}`;
  }

  function anchorActiveChunk({ smooth = true } = {}) {
    const scroll = byId("bookReaderScroll"); const active = scroll?.querySelector("[data-reading-chunk].is-active");
    if (!scroll || !active) return;
    const targetTop = Math.max(0, active.offsetTop - ((scroll.clientHeight - active.offsetHeight) / 2));
    scroll.scrollTo({ top: targetTop, behavior: smooth ? "smooth" : "auto" });
  }

  function selectReadingChunk(index, { scroll = true } = {}) {
    const chunks = [...document.querySelectorAll("[data-reading-chunk]")]; if (!chunks.length) return;
    hideRhythmControl();
    const next = Math.max(0, Math.min(chunks.length - 1, index)); state.activeChunk = next;
    if (!state.queuedBlockKeys.has(getReadingBlockKey(next))) state.chunkStartedAt = Date.now();
    chunks.forEach((item, itemIndex) => item.classList.toggle("is-active", itemIndex === next));
    if (scroll) anchorActiveChunk({ smooth: true });
  }

  async function advanceToNextBibleChapter() {
    const book = state.bible?.[state.bibleBook];
    if (!book) return false;
    if (state.bibleChapter < book.chapters.length - 1) state.bibleChapter += 1;
    else if (state.bibleBook < state.bible.length - 1) { state.bibleBook += 1; state.bibleChapter = 0; }
    else return false;
    state.bibleVerse = 0;
    await showBibleChapter();
    return true;
  }

  function renderBibleCompletedScreen() {
    const scroll = byId("bookReaderScroll");
    if (!scroll) return;
    const reading = readingWithQueuedBlocks();
    const stats = bibleCompletionStats(reading);
    const allComplete = stats.percent >= 100;
    scroll.innerHTML = `<section class="book-reader-hero bible-finished-card"><span>${allComplete ? "LEITURA CONCLUÍDA" : "FIM DA BÍBLIA"}</span>${approvedSvgMarkup()}<h2>${allComplete ? "Bíblia concluída" : "Você chegou ao fim"}</h2><strong>${stats.percent.toFixed(2)}%</strong><p>${Math.floor(Number(reading.exactPoints || 0))} pontos de leitura totais.</p><button type="button" data-bible-finished-close>Voltar à biblioteca</button></section>`;
    state.currentChunks = [];
    state.currentContext = null;
    setBibleReaderControls(false);
    setReaderOpen(true);
  }

  async function completeCurrentBibleChapter(context) {
    const completionKey = `${context.bookKey}:${context.chapterNumber}`;
    if (state.bibleCompletingKey) return false;
    state.bibleCompletingKey = completionKey;
    try {
      const saved = await flushAllReadingBlocks();
      if (!saved) throw new Error("Não foi possível salvar sua leitura. Confira a conexão e tente avançar novamente.");
      const payload = await apiFetch("/api/200/reading/bible-chapter", { method: "POST", body: JSON.stringify({ bookKey: context.bookKey, chapterNumber: context.chapterNumber, expectedBlocks: state.currentChunks.length }) });
      state.reading = payload?.reading || state.reading;
      window.dispatchEvent(new CustomEvent("project200:reading-updated"));
      const book = state.bible?.[state.bibleBook];
      const chapter = book?.chapters?.[state.bibleChapter];
      await showBibleChapterCompletion(state.reading, `${book?.name || context.bookKey} ${chapter?.number || context.chapterNumber}`);
      if (!await advanceToNextBibleChapter()) renderBibleCompletedScreen();
      return true;
    } finally {
      if (state.bibleCompletingKey === completionKey) state.bibleCompletingKey = "";
    }
  }

  async function finishCurrentChunkAndAdvance(chunk) {
    const index = Number(chunk.dataset.readingChunk || 0);
    if (index !== state.activeChunk) { selectReadingChunk(index); return; }
    const context = state.currentContext || {};
    const key = getReadingBlockKey(index);
    const isLastBibleChunk = context.type === "bible" && index === state.currentChunks.length - 1;
    if (state.queuedBlockKeys.has(key)) {
      if (context.type === "book") queueBookReadingPosition(context.bookKey, index + 1);
      if (isLastBibleChunk) {
        try { await completeCurrentBibleChapter(context); }
        catch (error) { const status = byId("booksStatus"); if (status) status.textContent = error.message; }
        return;
      }
      selectReadingChunk(index + 1);
      return;
    }
    const characters = String(chunk.textContent || "").trim().length; const minimumMs = (characters / READING_CHARACTERS_PER_SECOND) * 1000; const elapsed = Date.now() - state.chunkStartedAt;
    if (elapsed < minimumMs) { showRhythmControl(minimumMs); return; }
    hideRhythmControl();
    if (!state.queuedBlockKeys.has(key)) {
      state.queuedBlockKeys.add(key);
      state.pendingBlocks.push({ key, characters, readingType: context.type || "book", bookKey: context.bookKey, chapterNumber: context.chapterNumber });
    }
    if (context.type === "book") queueBookReadingPosition(context.bookKey, index + 1);
    if (!isLastBibleChunk) void flushReadingBlocks();
    state.readingBlocksSinceFeedback += 1;
    if (state.readingBlocksSinceFeedback >= 5 && !isLastBibleChunk) {
      state.readingBlocksSinceFeedback = 0;
      showPointsUpdate();
    }
    if (isLastBibleChunk) {
      try {
        state.readingBlocksSinceFeedback = 0;
        await completeCurrentBibleChapter(context);
      } catch (error) {
        const status = byId("booksStatus"); if (status) status.textContent = error.message;
      }
      return;
    }
    selectReadingChunk(index + 1);
  }

  function splitReadingParagraphs(text) {
    const source = String(text || "").replace(/\s+/g, " ").trim();
    if (!source) return [];
    const sentences = source.match(/[^.!?]+[.!?]+|[^.!?]+$/g) || [source];
    const chunks = [];
    let current = "";
    const commit = () => { if (current.trim()) chunks.push(current.trim()); current = ""; };
    sentences.forEach((sentence) => {
      let remaining = sentence.trim();
      while (remaining) {
        const candidate = `${current}${current ? " " : ""}${remaining}`.trim();
        if (candidate.length <= 400) { current = candidate; if (current.length >= 150 && /[.!?]$/.test(remaining)) commit(); break; }
        if (current.length >= 150) { commit(); continue; }
        const available = Math.max(1, 400 - current.length - (current ? 1 : 0));
        const minimumCut = Math.max(1, 150 - current.length - (current ? 1 : 0));
        const cutCandidates = [...remaining.matchAll(/[,.;!?]/g)].map((match) => match.index + 1).filter((index) => index >= minimumCut && index <= available);
        const cutAt = cutCandidates[cutCandidates.length - 1] || available;
        current = `${current}${current ? " " : ""}${remaining.slice(0, cutAt)}`.trim();
        commit();
        remaining = remaining.slice(cutAt).trim();
      }
    });
    commit();
    if (chunks.length > 1 && chunks[chunks.length - 1].length < 150) {
      const last = chunks[chunks.length - 1]; const previous = chunks[chunks.length - 2]; const combined = `${previous} ${last}`;
      if (combined.length <= 400) { chunks[chunks.length - 2] = combined; chunks.pop(); }
      else if (combined.length >= 300) {
        const lower = Math.max(150, combined.length - 400); const upper = Math.min(400, combined.length - 151);
        const boundaries = [...combined.matchAll(/[,.;!?]\s+/g)].map((match) => match.index + match[0].trimEnd().length).filter((index) => index >= lower && index <= upper);
        const splitAt = boundaries[boundaries.length - 1] || upper;
        chunks[chunks.length - 2] = combined.slice(0, splitAt).trim(); chunks[chunks.length - 1] = combined.slice(splitAt).trim();
      }
    }
    return chunks;
  }

  function parseBible(text) {
    const result = [];
    let currentBook = null;
    let currentChapter = null;
    String(text || "").replace(/\r/g, "").split("\n").forEach((raw) => {
      const line = raw.trim();
      const chapter = line.match(/^[»]?([^\[]+?)\s*\[(\d+)\]$/);
      if (chapter) {
        const name = chapter[1].replace(/^»/, "").trim();
        const key = name.normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/[^A-Za-z0-9]/g, "").toUpperCase();
        if (!currentBook || currentBook.key !== key) { currentBook = { name, key, chapters: [] }; result.push(currentBook); }
        currentChapter = { number: Number(chapter[2]), verses: [] }; currentBook.chapters.push(currentChapter); return;
      }
      const verse = line.match(/^(\d+)\s+(.+)/);
      if (verse && currentChapter) currentChapter.verses.push({ number: Number(verse[1]), text: verse[2].trim() });
    });
    return result.filter((book) => book.chapters.length);
  }

  async function loadBible() {
    if (state.bible) return state.bible;
    if (!state.bibleLoading) state.bibleLoading = fetch(`${apiOrigin()}/200/biblia-sagrada.txt`)
      .then((response) => { if (!response.ok) throw new Error("Não foi possível carregar a Bíblia."); return response.arrayBuffer(); })
      .catch(async () => {
        const offline = await getOfflineResponse("bible", "complete");
        if (!offline) throw new Error("Não foi possível carregar a Bíblia. Baixe antes para ler sem internet.");
        return offline.arrayBuffer();
      })
      .then((buffer) => { state.bible = parseBible(new TextDecoder("iso-8859-1").decode(buffer)); return state.bible; })
      .finally(() => { state.bibleLoading = null; });
    return state.bibleLoading;
  }

  function bibleChapterKey(book, chapter) {
    return `${book?.key || ""}:${Number(chapter?.number || 0)}`;
  }

  function setBibleReaderControls(visible, hasVersion = false) {
    const wand = byId("bibleRewriteButton");
    const nav = byId("bibleNav");
    if (wand) {
      wand.hidden = !visible;
      wand.classList.toggle("has-version", Boolean(visible && hasVersion));
      wand.disabled = Boolean(visible && state.bibleGeneratingKey);
      wand.setAttribute("aria-label", hasVersion ? "Substituir versão simples deste capítulo" : "Criar versão simples deste capítulo com Luna");
      wand.title = hasVersion ? "Atualizar versão simples" : "Criar versão simples com Luna";
    }
    if (nav) nav.hidden = !visible;
  }

  async function loadBibleVersion(book, chapter) {
    const key = bibleChapterKey(book, chapter);
    if (!key || key.endsWith(":0")) return null;
    if (state.bibleVersionLoading.has(key)) return state.bibleVersionLoading.get(key);
    const loading = (async () => {
      const cacheId = `${book.key}-${chapter.number}`;
      try {
        const payload = await apiFetch(`/api/200/reading/bible-version?bookKey=${encodeURIComponent(book.key)}&chapterNumber=${encodeURIComponent(chapter.number)}`);
        const version = payload?.version || null;
        state.bibleVersions.set(key, version);
        if (version) await putOfflineJson("bible-version", cacheId, { version }).catch(() => {});
        return version;
      } catch (error) {
        const offline = await getOfflineJson("bible-version", cacheId);
        if (offline && Object.prototype.hasOwnProperty.call(offline, "version")) {
          state.bibleVersions.set(key, offline.version || null);
          return offline.version || null;
        }
        throw error;
      } finally { state.bibleVersionLoading.delete(key); }
    })();
    state.bibleVersionLoading.set(key, loading);
    return loading;
  }

  function renderSelectableReader({ title, subtitle, chunks, selected = 0, chapterLabel = "", context = null }) {
    const scroll = byId("bookReaderScroll");
    if (!scroll) return;
    scroll.innerHTML = `<section class="book-reader-hero book-reader-compact"><h2>${escapeHtml(title)}</h2><p>${escapeHtml(subtitle)}</p><small class="book-reader-gesture-hint">Deslize para cima ou para baixo para trocar de trecho</small></section><section class="book-reader-pages book-reader-chunks">${chapterLabel ? `<span class="book-page-number">${escapeHtml(chapterLabel)}</span>` : ""}${chunks.map((chunk, index) => `<button type="button" class="book-reading-chunk${index === selected ? " is-active" : ""}" data-reading-chunk="${index}">${escapeHtml(chunk)}</button>`).join("")}</section>`;
    state.currentChunks = chunks; state.currentContext = context; state.activeChunk = selected; state.chunkStartedAt = Date.now();
    if (context?.type !== "bible") setBibleReaderControls(false);
    setReaderOpen(true);
    window.requestAnimationFrame(() => anchorActiveChunk({ smooth: false }));
  }

  function approvedSvgMarkup() {
    return '<svg class="bible-approved-icon" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9" fill="currentColor"/><path d="m7.8 12.2 2.6 2.6 5.9-6" fill="none" stroke="#07120d" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/></svg>';
  }

  function bibleCompletionStats(reading = readingWithQueuedBlocks()) {
    const books = Array.isArray(state.bible) ? state.bible : [];
    const completed = new Set(reading?.completedBibleChapters || []);
    const allChapterKeys = books.flatMap((item) => item.chapters.map((part) => `${item.key}:${part.number}`));
    const completedChapterCount = allChapterKeys.reduce((total, key) => total + (completed.has(key) ? 1 : 0), 0);
    const bibleCharacters = Math.max(0, Math.min(BIBLE_TOTAL_CHARACTERS, Number(reading?.bibleCharacters || 0)));
    return {
      totalChapters: allChapterKeys.length || BIBLE_TOTAL_CHAPTERS,
      completedChapterCount,
      bibleCharacters,
      percent: bibleCharacters * 100 / BIBLE_TOTAL_CHARACTERS
    };
  }

  function closeBiblePickerMenus(except = "") {
    document.querySelectorAll("[data-bible-picker-menu]").forEach((menu) => {
      const keepOpen = except && menu.dataset.biblePickerMenu === except;
      menu.hidden = !keepOpen;
    });
    document.querySelectorAll("[data-bible-picker-toggle]").forEach((button) => {
      button.setAttribute("aria-expanded", button.dataset.biblePickerToggle === except ? "true" : "false");
    });
  }

  function biblePickerMarkup(type, label, options) {
    const ariaLabel = type === "book" ? "Escolher livro da Bíblia" : "Escolher capítulo da Bíblia";
    return `<div class="bible-picker"><button class="bible-picker-trigger" type="button" data-bible-picker-toggle="${type}" aria-label="${ariaLabel}" aria-expanded="false"><span>${escapeHtml(label)}</span><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m7 10 5 5 5-5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg></button><div class="bible-picker-menu" data-bible-picker-menu="${type}" hidden>${options.join("")}</div></div>`;
  }

  function renderBibleReader() {
    const book = state.bible?.[state.bibleBook]; const chapter = book?.chapters?.[state.bibleChapter];
    if (!book || !chapter) return;
    const version = state.bibleVersions.get(bibleChapterKey(book, chapter)) || null;
    const verses = Array.isArray(version?.verses) && version.verses.length === chapter.verses.length ? version.verses : chapter.verses;
    const paragraphs = splitReadingParagraphs(verses.map((verse) => verse.text).join(" "));
    const verseOffset = verses.slice(0, state.bibleVerse).reduce((sum, verse) => sum + verse.text.length + 1, 0);
    let coveredCharacters = 0;
    const selected = Math.max(0, paragraphs.findIndex((paragraph) => { const includesOffset = verseOffset < coveredCharacters + paragraph.length + 1; coveredCharacters += paragraph.length + 1; return includesOffset; }));
    state.activeChunk = selected;
    const reading = readingWithQueuedBlocks();
    const completed = new Set(reading.completedBibleChapters || []);
    const stats = bibleCompletionStats(reading);
    const bookOptions = state.bible.map((item, index) => {
      const approved = item.chapters.every((part) => completed.has(`${item.key}:${part.number}`));
      return `<button type="button" class="bible-picker-option${index === state.bibleBook ? " is-selected" : ""}" data-bible-book-option="${index}" aria-selected="${index === state.bibleBook ? "true" : "false"}"><span>${escapeHtml(item.name)}</span>${approved ? approvedSvgMarkup() : ""}</button>`;
    });
    const chapterOptions = book.chapters.map((item, index) => {
      const approved = completed.has(`${book.key}:${item.number}`);
      return `<button type="button" class="bible-picker-option${index === state.bibleChapter ? " is-selected" : ""}" data-bible-chapter-option="${index}" aria-selected="${index === state.bibleChapter ? "true" : "false"}"><span>Cap. ${item.number}</span>${approved ? approvedSvgMarkup() : ""}</button>`;
    });
    const selector = `${biblePickerMarkup("book", book.name, bookOptions)}${biblePickerMarkup("chapter", `Cap. ${chapter.number}`, chapterOptions)}<select id="bibleVerseSelect" aria-label="Versículo da Bíblia">${verses.map((item, index) => `<option value="${index}">V. ${item.number}</option>`).join("")}</select>`;
    const progressLabel = `${stats.percent.toFixed(2)}% completo`;
    renderSelectableReader({ title: `${book.name} | Capítulo ${chapter.number}`, subtitle: `${progressLabel}${version ? " · versão simples por Luna" : ""}`, chunks: paragraphs, selected, chapterLabel: `${book.name} ${chapter.number}`, context: { type: "bible", bookKey: book.key, chapterNumber: chapter.number } });
    const nav = byId("bibleNav");
    if (nav) nav.innerHTML = selector;
    setBibleReaderControls(true, Boolean(version));
    byId("bibleVerseSelect").value = String(state.bibleVerse);
    byId("bibleVerseSelect").onchange = (event) => { state.bibleVerse = Number(event.target.value); renderBibleReader(); };
  }

  async function showBibleChapter() {
    const book = state.bible?.[state.bibleBook]; const chapter = book?.chapters?.[state.bibleChapter];
    if (!book || !chapter) return;
    renderBibleReader();
    try { await loadBibleVersion(book, chapter); renderBibleReader(); } catch { /* A versão original continua disponível. */ }
  }

  async function rewriteCurrentBibleChapter() {
    const book = state.bible?.[state.bibleBook]; const chapter = book?.chapters?.[state.bibleChapter];
    if (!book || !chapter || state.bibleGeneratingKey) return;
    const key = bibleChapterKey(book, chapter);
    const existing = state.bibleVersions.get(key);
    if (existing && !window.confirm("Tem certeza substituir essa versão?")) return;
    const overlay = ensureBooksOverlay("bibleRewriteOverlay");
    overlay.innerHTML = `<div class="reading-feedback-card"><span>LUNA</span><div class="reading-clock">✦</div><h2>Reescrevendo ${escapeHtml(book.name)} ${chapter.number}</h2><p>Preservando cada versículo e deixando a linguagem mais simples e atual...</p></div>`;
    overlay.hidden = false;
    state.bibleGeneratingKey = key;
    setBibleReaderControls(true, Boolean(existing));
    try {
      const payload = await apiFetch("/api/200/reading/bible-version", { method: "POST", body: JSON.stringify({ bookKey: book.key, chapterNumber: chapter.number }) });
      if (!payload?.version) throw new Error("Luna não devolveu uma nova versão do capítulo.");
      state.bibleVersions.set(key, payload.version);
      await putOfflineJson("bible-version", `${book.key}-${chapter.number}`, { version: payload.version }).catch(() => {});
      renderBibleReader();
    } catch (error) {
      const status = byId("booksStatus");
      if (status) status.textContent = error instanceof Error ? error.message : "Não foi possível criar a versão simples.";
    } finally {
      state.bibleGeneratingKey = "";
      overlay.hidden = true;
      setBibleReaderControls(true, Boolean(state.bibleVersions.get(key)));
    }
  }

  async function enterBibleReader() {
    const status = byId("booksStatus"); if (status) status.textContent = "Abrindo Bíblia Sagrada...";
    try { await Promise.all([loadBible(), loadReadingProgress()]); await showBibleChapter(); if (status) status.textContent = ""; } catch (error) { if (status) status.textContent = error.message; }
  }

  function ensureBooksWorkspaceOpen() {
    const booksModal = byId("booksModal");
    if (booksModal?.classList.contains("active")) return;
    const opener = document.querySelector('[data-open-modal="booksModal"]');
    if (opener) opener.click();
    else if (booksModal) { booksModal.classList.add("active"); booksModal.setAttribute("aria-hidden", "false"); document.body.classList.add("modal-open"); void loadLibrary({ quiet: true }); void loadReadingProgress(); }
  }

  function renderBibleWelcome() {
    const modal = ensureBooksOverlay("bibleWelcomeOverlay");
    const stats = bibleCompletionStats();
    modal.innerHTML = `<div class="bible-welcome-card"><span>BÍBLIA SAGRADA</span><div class="bible-welcome-progress" aria-label="${stats.percent.toFixed(2)}% da Bíblia lida"><strong>${stats.percent.toFixed(2)}%</strong></div><h2>Continue sua leitura</h2><p>Leia no seu ritmo e transforme cada trecho em progresso.</p><button type="button" data-bible-read>Iniciar leitura</button><button type="button" class="is-secondary" data-bible-plan>Plano de leitura</button><button type="button" class="is-ghost" data-bible-close>Agora não</button></div>`;
    modal.hidden = false;
  }

  function openBible() {
    ensureBooksWorkspaceOpen();
    renderBibleWelcome();
    void Promise.all([loadBible(), loadReadingProgress()]).then(renderBibleWelcome).catch(() => {});
  }

  const planSample = "No princípio criou Deus os céus e a terra. A terra era sem forma e vazia; havia trevas sobre a face do abismo, mas o Espírito de Deus pairava sobre as águas. Então Deus disse: haja luz. E houve luz. Deus viu que a luz era boa e separou a luz das trevas.";
  const planDurations = [{ days: 7, label: "7 dias" }, { days: 15, label: "15 dias" }, ...Array.from({ length: 36 }, (_, index) => ({ months: index + 1, label: index < 11 ? `${index + 1} ${index ? "meses" : "mês"}` : `${Math.floor((index + 1) / 12)} ano${index + 1 >= 24 ? "s" : ""}${(index + 1) % 12 ? ` e ${(index + 1) % 12} mês${(index + 1) % 12 > 1 ? "es" : ""}` : ""}` }))];
  function defaultBibleSchedule() {
    const today = new Date(); const startsOn = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, "0")}-${String(today.getDate()).padStart(2, "0")}`;
    return { frequency: "daily", interval: 1, intervalUnit: "day", weekDays: [0,1,2,3,4,5,6], avoidDays: [], monthlyMode: "weekday", monthDay: today.getDate(), monthlyOrdinalIndex: 0, monthlyWeekdayIndex: today.getDay(), startsOn, endMode: "never", endsOn: "", count: 10, notification: { mode: "at_time", customAmount: 10, customUnit: "minutes" } };
  }
  function repeatDaysFromSchedule(config) {
    const cfg = config || {};
    if (cfg.frequency === "none") return [];
    if (cfg.intervalUnit === "week") return [...new Set(Array.isArray(cfg.weekDays) ? cfg.weekDays : [])].filter((day) => day >= 0 && day <= 6).sort();
    if (cfg.intervalUnit === "day") {
      const avoided = new Set(cfg.frequency === "periodic" && Array.isArray(cfg.avoidDays) ? cfg.avoidDays : []);
      return [0,1,2,3,4,5,6].filter((day) => !avoided.has(day));
    }
    return [Math.max(0, Math.min(6, Number(cfg.monthlyWeekdayIndex ?? new Date().getDay())))];
  }
  function hydrateBiblePlan() {
    const saved = state.reading?.biblePlan;
    if (!saved) return;
    state.plan = { ...state.plan, ...saved, repeatDays: Array.isArray(saved.repeatDays) ? saved.repeatDays : state.plan.repeatDays, scheduleConfig: saved.scheduleConfig || state.plan.scheduleConfig };
    const durationIndex = planDurations.findIndex((item) => Number(item.days || 0) === Number(saved.durationDays || 0) && Number(item.months || 0) === Number(saved.durationMonths || 0));
    if (durationIndex >= 0) state.plan.durationIndex = durationIndex;
    const modalApi = window.project200DailyRepetitionModal;
    if (state.plan.scheduleConfig && typeof modalApi?.label === "function") state.plan.scheduleLabel = modalApi.label(state.plan.scheduleConfig, { fallback: "Definir repetição", maxLength: 34 });
  }
  function openBiblePlan(step = 1) {
    state.planStep = step; const modal = ensureBooksOverlay("biblePlanOverlay"); modal.hidden = false;
    if (step === 1) modal.innerHTML = `<div class="bible-plan-card"><span>1 DE 4 · TEMPO DE LEITURA</span><h2>Vamos definir seu tempo de leitura</h2><p>Toque e leia o trecho no seu ritmo natural.</p><button data-plan-read>Ler texto</button><button class="is-ghost" data-plan-close>Cancelar</button></div>`;
    if (step === 2) { modal.innerHTML = `<div class="bible-plan-card plan-reading"><span>O texto vai aparecer na tela<br>Leia no seu ritmo natural</span><strong id="planCountdown">Começa em 5...</strong><p id="planSample" hidden>${escapeHtml(planSample)}</p><button id="planFinish" hidden data-plan-finish>Finalizar leitura</button></div>`; let count = 5; const timer = window.setInterval(() => { count -= 1; const label = byId("planCountdown"); if (count > 0 && label) label.textContent = `Começa em ${count}...`; else { window.clearInterval(timer); if (label) label.hidden = true; byId("planSample").hidden = false; byId("planFinish").hidden = false; state.planStartedAt = Date.now(); } }, 1000); }
    if (step === 3) modal.innerHTML = `<div class="bible-plan-card"><span>2 DE 4 · SEU RITMO</span><h2>${state.plan.lettersPerSecond.toFixed(1)} letras por segundo</h2><p>Usaremos esse ritmo para calcular sua leitura diária.</p><button data-plan-next>Continuar</button></div>`;
    if (step === 4) renderBiblePlanDuration(modal);
    if (step === 5) renderBiblePlanSchedule(modal);
  }
  function calculateBibleDailyMinutes() {
    const duration = planDurations[Math.max(0, Number(state.plan.durationIndex ?? 13))];
    const days = duration.days || duration.months * 30;
    const activeDays = Math.max(1, state.plan.repeatDays.length);
    return Math.max(1, Math.ceil(BIBLE_TOTAL_CHARACTERS / Math.max(1, state.plan.lettersPerSecond) / ((days / 7) * activeDays) / 60));
  }
  function renderBiblePlanDuration(modal = byId("biblePlanOverlay")) {
    const index = Math.max(0, Number(state.plan.durationIndex ?? 13)); state.plan.durationIndex = index; const duration = planDurations[index];
    const dailyMinutes = calculateBibleDailyMinutes(); state.plan.dailyMinutes = dailyMinutes;
    const time = dailyMinutes >= 60 ? `${Math.floor(dailyMinutes / 60)}h ${dailyMinutes % 60}min` : `${dailyMinutes} minutos`;
    modal.innerHTML = `<div class="bible-plan-card"><span>3 DE 4 · PRAZO</span><h2>Quer ler em quanto tempo?</h2><div class="plan-duration"><button data-plan-prev>‹</button><strong>${duration.label}</strong><button data-plan-next-duration>›</button></div><div class="plan-daily"><small>Você vai ler</small><strong>${time}</strong><small>Por dia</small></div><button data-plan-schedule>Continuar</button></div>`;
  }
  function renderBiblePlanSchedule(modal = byId("biblePlanOverlay")) {
    const modalApi = window.project200DailyRepetitionModal;
    const label = typeof modalApi?.label === "function" ? modalApi.label(state.plan.scheduleConfig || defaultBibleSchedule(), { fallback: "Definir repetição", maxLength: 34 }) : (state.plan.scheduleLabel || "Todos os dias");
    state.plan.scheduleLabel = label;
    modal.innerHTML = `<div class="bible-plan-card"><span>4 DE 4 · REPETIÇÃO</span><h2>Quando você quer ler?</h2><button type="button" class="plan-repeat-choice" data-plan-open-repetition><span><small>Repetição</small><strong>${escapeHtml(label)}</strong></span><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m4 16.5-.5 4 4-.5L19 8.5 15.5 5 4 16.5Zm12-13 3.5 3.5 1.2-1.2a1.4 1.4 0 0 0 0-2l-.5-.5a1.4 1.4 0 0 0-2 0L16 3.5Z" fill="currentColor"/></svg></button><p class="plan-save-status" id="biblePlanStatus"></p><button data-plan-save>Criar plano de leitura</button></div>`;
  }
  async function saveBiblePlan() {
    const status = byId("biblePlanStatus"); const button = byId("biblePlanOverlay")?.querySelector("[data-plan-save]");
    if (!state.plan.repeatDays.length) { if (status) status.textContent = "Escolha pelo menos um dia de leitura."; return; }
    if (button) button.disabled = true; if (status) status.textContent = "Criando sua missão de leitura...";
    state.plan.dailyMinutes = calculateBibleDailyMinutes();
    const duration = planDurations[state.plan.durationIndex]; const modalApi = window.project200DailyRepetitionModal; const payload = { profile: typeof modalApi?.getProfileName === "function" ? modalApi.getProfileName() : "Usuario", lettersPerSecond: state.plan.lettersPerSecond, durationDays: duration.days || 0, durationMonths: duration.months || 0, dailyMinutes: state.plan.dailyMinutes, repeatDays: state.plan.repeatDays, scheduleConfig: state.plan.scheduleConfig || defaultBibleSchedule() };
    try {
      const result = await apiFetch("/api/200/reading/bible-plan", { method: "PUT", body: JSON.stringify(payload) }); state.reading = result?.reading || state.reading; window.dispatchEvent(new CustomEvent("project200:reading-updated")); byId("biblePlanOverlay").hidden = true; byId("bibleWelcomeOverlay").hidden = true; void enterBibleReader();
    } catch (error) {
      if (status) status.textContent = error instanceof Error ? error.message : "Não foi possível criar o plano.";
      if (button) button.disabled = false;
    }
  }

  function schedulePoll() {
    window.clearTimeout(state.pollTimer);
    if (!state.books.some((book) => ["queued", "generating"].includes(book.status))) return;
    state.pollTimer = window.setTimeout(() => void loadLibrary({ quiet: true }), 5000);
  }

  async function loadLibrary({ quiet = false } = {}) {
    if (state.loading) return;
    state.loading = true;
    if (!quiet && byId("booksStatus")) byId("booksStatus").textContent = "Abrindo a biblioteca geral...";
    try {
      const payload = await apiFetch("/api/200/books");
      const downloaded = new Map(offlineBooks().map((book) => [String(book.id), book]));
      state.books = Array.isArray(payload?.books) ? payload.books.map((book) => downloaded.has(String(book.id)) ? { ...book, offlineDownloaded: true } : book) : [];
      downloaded.forEach((book, id) => { if (!state.books.some((item) => String(item.id) === id)) state.books.push(book); });
      state.isAdmin = Boolean(payload?.isAdmin);
      renderLibrary();
      if (byId("booksStatus")) byId("booksStatus").textContent = state.books.some((book) => ["queued", "generating"].includes(book.status))
        ? "Luna está escrevendo. Você pode sair: o livro continua sendo criado no servidor."
        : "";
      schedulePoll();
    } catch (error) {
      const downloaded = offlineBooks();
      if (downloaded.length) {
        state.books = downloaded;
        renderLibrary();
        if (byId("booksStatus")) byId("booksStatus").textContent = "Sem internet: mostrando os livros baixados neste aparelho.";
      } else if (byId("booksStatus")) byId("booksStatus").textContent = error instanceof Error ? error.message : "Falha ao abrir a biblioteca.";
    } finally {
      state.loading = false;
    }
  }

  function setCreateOpen(open) {
    const layer = byId("bookCreateLayer");
    if (!layer) return;
    layer.hidden = !open;
    layer.setAttribute("aria-hidden", open ? "false" : "true");
    if (open) window.setTimeout(() => byId("bookTitleInput")?.focus(), 60);
  }

  function setReaderOpen(open) {
    const layer = byId("bookReaderLayer");
    if (!layer) return;
    layer.hidden = !open;
    layer.setAttribute("aria-hidden", open ? "false" : "true");
    layer.closest(".books-shell")?.classList.toggle("is-reading", open);
    if (!open) setBibleReaderControls(false);
  }

  async function openBook(bookId) {
    const status = byId("booksStatus");
    const known = state.books.find((book) => book.id === bookId);
    if (known?.status !== "ready") {
      if (status) status.textContent = known?.errorMessage || known?.feedback || "Este livro ainda está sendo escrito.";
      return;
    }
    if (status) status.textContent = "Carregando páginas...";
    try {
      const readingProgressPromise = loadReadingProgress();
      let payload = null;
      try { payload = await apiFetch(`/api/200/books/${encodeURIComponent(bookId)}`); }
      catch (networkError) {
        payload = await getOfflineJson("book", bookId);
        if (!payload) throw networkError;
      }
      const book = payload?.book;
      const scroll = byId("bookReaderScroll");
      if (!book || !scroll) throw new Error("Livro indisponível.");
      let bookChunkIndex = 0;
      const pages = (Array.isArray(book.pages) ? book.pages : []).map((page) => `
        <article class="book-page"><span class="book-page-number">Página ${Number(page.pageNumber || 0)}</span>${page.title ? `<h3>${escapeHtml(page.title)}</h3>` : ""}${splitReadingParagraphs(page.content).map((chunk) => { const index = bookChunkIndex++; return `<button type="button" class="book-reading-chunk${index === 0 ? " is-active" : ""}" data-reading-chunk="${index}">${escapeHtml(chunk)}</button>`; }).join("")}</article>`).join("");
      scroll.innerHTML = `
        <section class="book-reader-hero">
          ${bookCoverMarkup(book, "book-reader-cover")}
        </section>
        <section class="book-reader-pages">
          ${pages}
        </section>`;
      void hydrateOfflineCoverImages();
      scroll.scrollTop = 0;
      await readingProgressPromise;
      state.currentChunks = [...scroll.querySelectorAll("[data-reading-chunk]")].map((item) => item.textContent || "");
      state.currentContext = { type: "book", bookKey: book.id, chapterNumber: 0 };
      state.activeChunk = getBookResumePosition(book.id, state.currentChunks.length); state.chunkStartedAt = Date.now();
      [...scroll.querySelectorAll("[data-reading-chunk]")].forEach((item, index) => item.classList.toggle("is-active", index === state.activeChunk));
      setReaderOpen(true);
      window.requestAnimationFrame(() => anchorActiveChunk({ smooth: false }));
      if (status) status.textContent = "";
    } catch (error) {
      if (status) status.textContent = error instanceof Error ? error.message : "Não foi possível abrir o livro.";
    }
  }

  async function submitBook(event) {
    event.preventDefault();
    const submit = byId("bookCreateSubmit");
    const message = byId("bookCreateMessage");
    const categories = [...(byId("bookCategoryChoices")?.querySelectorAll("input:checked") || [])].map((input) => input.value);
    if (!categories.length) {
      if (message) message.textContent = "Escolha pelo menos uma categoria para o livro.";
      return;
    }
    const payload = {
      title: byId("bookTitleInput")?.value || "",
      authorName: byId("bookAuthorNameInput")?.value || "",
      categories,
      chapterCount: Number(byId("bookChapterCountInput")?.value || 1),
      literaryStyle: state.literaryStyle,
      coverStyle: byId("bookCoverStyleSelect")?.value || "Editorial cinematográfica",
      pageCount: Number(byId("bookPageCountInput")?.value || 12),
      contextPrompt: byId("bookContextInput")?.value || ""
    };
    if (submit) submit.disabled = true;
    if (message) message.textContent = "Enviando para Luna...";
    try {
      const result = await apiFetch("/api/200/books", { method: "POST", body: JSON.stringify(payload) });
      if (event.currentTarget) event.currentTarget.reset();
      state.literaryStyle = "Romance";
      state.selectedBookCategories = [];
      document.querySelectorAll("[data-book-style]").forEach((chip) => chip.classList.toggle("is-selected", chip.dataset.bookStyle === state.literaryStyle));
      renderBookCategoryChoices();
      setCreateOpen(false);
      if (byId("booksStatus")) byId("booksStatus").textContent = `“${result?.book?.title || "Livro"}” entrou na fila. Luna continuará escrevendo mesmo se você fechar.`;
      await loadLibrary({ quiet: true });
    } catch (error) {
      if (message) message.textContent = error instanceof Error ? error.message : "Não foi possível criar o livro.";
    } finally {
      if (submit) submit.disabled = false;
    }
  }

  function openCoverEditor(book) {
    if (!state.isAdmin || !book) return;
    state.coverEditorBook = book;
    const modal = ensureBooksOverlay("bookCoverEditorOverlay");
    modal.innerHTML = `<form class="book-cover-editor" id="bookCoverRegenerateForm"><span>CAPA DO LIVRO</span><h2>${escapeHtml(book.title)}</h2><p>A IA vai desenhar o título e “Um livro de ${escapeHtml(book.authorName)}” diretamente na nova imagem.</p><label><small>Estilo da capa</small><select id="bookCoverRegenerateStyle">${COVER_STYLES.map((style) => `<option ${style === book.coverStyle ? "selected" : ""}>${escapeHtml(style)}</option>`).join("")}</select></label><label><small>Prompt adicional</small><textarea id="bookCoverRegeneratePrompt" maxlength="1800" placeholder="Ex.: uma cena noturna com contraste dourado, sem pessoas..."></textarea></label><p class="book-cover-editor-status" id="bookCoverEditorStatus"></p><button type="submit" class="is-primary" id="bookCoverRegenerateSubmit">Gerar nova capa</button><button type="button" class="is-ghost" data-cover-editor-close>Cancelar</button></form>`;
    modal.hidden = false;
  }

  async function regenerateCover(event) {
    event.preventDefault();
    const book = state.coverEditorBook; if (!state.isAdmin || !book) return;
    const submit = byId("bookCoverRegenerateSubmit"); const status = byId("bookCoverEditorStatus");
    if (submit) submit.disabled = true;
    if (status) status.textContent = "Gerando a nova arte da capa...";
    try {
      const payload = await apiFetch(`/api/200/books/${encodeURIComponent(book.id)}/cover`, { method: "POST", body: JSON.stringify({ coverStyle: byId("bookCoverRegenerateStyle")?.value || book.coverStyle, coverPrompt: byId("bookCoverRegeneratePrompt")?.value || "" }) });
      const updated = payload?.book;
      if (updated) state.books = state.books.map((item) => item.id === updated.id ? { ...item, ...updated, authorName: item.authorName } : item);
      renderLibrary();
      byId("bookCoverEditorOverlay").hidden = true;
    } catch (error) {
      if (status) status.textContent = error instanceof Error ? error.message : "Não foi possível gerar a nova capa.";
    } finally {
      if (submit) submit.disabled = false;
    }
  }

  document.addEventListener("click", (event) => {
    const openButton = event.target.closest('[data-open-modal="booksModal"]');
    if (openButton) window.setTimeout(() => { void loadLibrary(); void loadReadingProgress(); }, 0);
    const viewButton = event.target.closest("[data-books-view]");
    if (viewButton) {
      state.booksView = String(viewButton.dataset.booksView || "home");
      state.activeBookCategory = "";
      renderLibrary();
      byId("booksHome")?.scrollTo({ top: 0, behavior: "smooth" });
      return;
    }
    const categoryButton = event.target.closest("[data-books-category]");
    if (categoryButton) {
      state.activeBookCategory = String(categoryButton.dataset.booksCategory || "");
      state.booksView = "explore";
      renderLibrary();
      return;
    }
    if (event.target.closest("#booksCreateMineButton")) {
      state.booksView = "mine";
      state.activeBookCategory = "";
      renderLibrary();
      setCreateOpen(true);
    }
    if (event.target.closest("#closeBookCreate")) setCreateOpen(false);
    if (event.target.closest("#closeBookReader")) { void flushReadingBlocks({ force: true }); void flushReadingPosition({ force: true }); setReaderOpen(false); }
    const downloadBookButton = event.target.closest("[data-download-book-id]");
    if (downloadBookButton) { event.preventDefault(); event.stopPropagation(); void downloadBook(String(downloadBookButton.dataset.downloadBookId || ""), downloadBookButton); return; }
    const downloadBibleButton = event.target.closest("[data-download-bible]");
    if (downloadBibleButton) { event.preventDefault(); event.stopPropagation(); void downloadBible(downloadBibleButton); return; }
    if (event.target.closest("[data-open-bible]")) openBible();
    if (event.target.closest("#bibleRewriteButton")) void rewriteCurrentBibleChapter();
    if (event.target.closest("[data-bible-close]")) byId("bibleWelcomeOverlay").hidden = true;
    if (event.target.closest("[data-bible-finished-close]")) { setReaderOpen(false); return; }
    if (event.target.closest("[data-bible-read]")) { byId("bibleWelcomeOverlay").hidden = true; void enterBibleReader(); }
    if (event.target.closest("[data-bible-plan]")) void loadReadingProgress().then(() => { byId("bibleWelcomeOverlay").hidden = true; hydrateBiblePlan(); openBiblePlan(1); });
    if (event.target.closest("[data-plan-close]")) byId("biblePlanOverlay").hidden = true;
    if (event.target.closest("[data-plan-read]")) openBiblePlan(2);
    if (event.target.closest("[data-plan-finish]")) { state.plan.lettersPerSecond = planSample.length / Math.max(1, (Date.now() - state.planStartedAt) / 1000); openBiblePlan(3); }
    if (event.target.closest("[data-plan-next]")) openBiblePlan(4);
    if (event.target.closest("[data-plan-prev]")) { state.plan.durationIndex = Math.max(0, state.plan.durationIndex - 1); renderBiblePlanDuration(); }
    if (event.target.closest("[data-plan-next-duration]")) { state.plan.durationIndex = Math.min(planDurations.length - 1, state.plan.durationIndex + 1); renderBiblePlanDuration(); }
    if (event.target.closest("[data-plan-schedule]")) openBiblePlan(5);
    if (event.target.closest("[data-plan-open-repetition]")) {
      const modalApi = window.project200DailyRepetitionModal;
      if (typeof modalApi?.open === "function") modalApi.open("bible-plan", (config) => {
        state.plan.scheduleConfig = config;
        state.plan.repeatDays = repeatDaysFromSchedule(config);
        state.plan.scheduleLabel = typeof modalApi.label === "function" ? modalApi.label(config, { fallback: "Definir repetição", maxLength: 34 }) : "Personalizado";
        renderBiblePlanSchedule();
      }, state.plan.scheduleConfig || defaultBibleSchedule());
    }
    const planDay = event.target.closest("[data-plan-day]");
    if (planDay) { const day = Number(planDay.dataset.planDay); state.plan.repeatDays = state.plan.repeatDays.includes(day) ? state.plan.repeatDays.filter((item) => item !== day) : [...state.plan.repeatDays, day].sort(); if (!state.plan.repeatDays.length) state.plan.repeatDays = [day]; renderBiblePlanSchedule(); }
    if (event.target.closest("[data-plan-save]")) void saveBiblePlan();
    if (event.target.closest("[data-cover-editor-close]")) byId("bookCoverEditorOverlay").hidden = true;
    const pickerToggle = event.target.closest("[data-bible-picker-toggle]");
    if (pickerToggle) {
      const type = String(pickerToggle.dataset.biblePickerToggle || "");
      const menu = document.querySelector(`[data-bible-picker-menu="${type}"]`);
      closeBiblePickerMenus(menu?.hidden ? type : "");
      return;
    }
    const bookOption = event.target.closest("[data-bible-book-option]");
    if (bookOption) {
      state.bibleBook = Number(bookOption.dataset.bibleBookOption || 0); state.bibleChapter = 0; state.bibleVerse = 0;
      closeBiblePickerMenus(); void showBibleChapter(); return;
    }
    const chapterOption = event.target.closest("[data-bible-chapter-option]");
    if (chapterOption) {
      state.bibleChapter = Number(chapterOption.dataset.bibleChapterOption || 0); state.bibleVerse = 0;
      closeBiblePickerMenus(); void showBibleChapter(); return;
    }
    if (!event.target.closest(".bible-picker")) closeBiblePickerMenus();
    if (event.target.closest("[data-reading-chunk]")) return;
    const style = event.target.closest("[data-book-style]");
    if (style) {
      state.literaryStyle = String(style.dataset.bookStyle || "Romance");
      document.querySelectorAll("[data-book-style]").forEach((chip) => chip.classList.toggle("is-selected", chip === style));
    }
    const card = event.target.closest("[data-book-id]");
    if (card) void openBook(String(card.dataset.bookId || ""));
  });
  byId("booksSearchInput")?.addEventListener("input", (event) => {
    state.bookSearch = String(event.currentTarget.value || "").trim();
    renderLibrary();
  });
  byId("booksSearchInput")?.closest(".books-search")?.addEventListener("click", () => {
    if (window.matchMedia("(max-width: 760px)").matches) byId("booksSearchInput")?.focus();
  });
  renderBookCategoryChoices();
  byId("bookCreateForm")?.addEventListener("submit", submitBook);
  byId("bookPageCountInput")?.addEventListener("input", (event) => {
    const pages = Math.max(1, Math.min(200, Number(event.currentTarget.value || 1) || 1));
    const chapters = byId("bookChapterCountInput");
    if (!chapters) return;
    chapters.max = String(pages);
    if (Number(chapters.value || 1) > pages) chapters.value = String(pages);
  });
  byId("bookCreateForm")?.addEventListener("reset", () => window.setTimeout(() => {
    const pages = byId("bookPageCountInput");
    const chapters = byId("bookChapterCountInput");
    if (pages && chapters) chapters.max = String(Math.max(1, Number(pages.value || 12) || 12));
  }, 0));
  document.addEventListener("submit", (event) => {
    if (event.target?.id === "bookCoverRegenerateForm") void regenerateCover(event);
  });
  document.addEventListener("contextmenu", (event) => {
    const card = event.target.closest("[data-book-id]");
    if (!state.isAdmin || !card) return;
    const book = state.books.find((item) => item.id === String(card.dataset.bookId || ""));
    if (!book) return;
    event.preventDefault();
    openCoverEditor(book);
  });
  const readerScroll = byId("bookReaderScroll");
  function navigateReader(direction) {
    const chunks = [...document.querySelectorAll("[data-reading-chunk]")];
    if (!chunks.length) return;
    if (direction < 0) { selectReadingChunk(state.activeChunk - 1); return; }
    const active = chunks[state.activeChunk];
    if (active) void finishCurrentChunkAndAdvance(active);
  }
  readerScroll?.addEventListener("wheel", (event) => {
    if (!byId("bookReaderLayer")?.hidden) event.preventDefault();
  }, { passive: false });
  readerScroll?.addEventListener("touchstart", (event) => {
    if (event.target.closest(".bible-nav")) { state.readerTouch = null; return; }
    const touch = event.changedTouches?.[0];
    state.readerTouch = touch ? { x: touch.clientX, y: touch.clientY } : null;
  }, { passive: true });
  readerScroll?.addEventListener("touchmove", (event) => {
    if (state.readerTouch) event.preventDefault();
  }, { passive: false });
  readerScroll?.addEventListener("touchend", (event) => {
    const start = state.readerTouch; state.readerTouch = null;
    const touch = event.changedTouches?.[0];
    if (!start || !touch) return;
    const vertical = touch.clientY - start.y; const horizontal = touch.clientX - start.x;
    if (Math.abs(vertical) < 36 || Math.abs(vertical) < Math.abs(horizontal)) return;
    navigateReader(vertical < 0 ? 1 : -1);
  }, { passive: true });
  readerScroll?.addEventListener("touchcancel", () => { state.readerTouch = null; }, { passive: true });
  document.addEventListener("keydown", (event) => {
    if (!['ArrowUp', 'ArrowDown'].includes(event.key) || byId("bookReaderLayer")?.hidden) return;
    if (event.target?.closest?.("input, textarea, select, [contenteditable='true']")) return;
    event.preventDefault();
    navigateReader(event.key === "ArrowDown" ? 1 : -1);
  });
  document.addEventListener("visibilitychange", () => {
    if (document.hidden) { void flushReadingBlocks({ force: true }); void flushReadingPosition({ force: true }); }
    if (!document.hidden && byId("booksModal")?.classList.contains("active")) void loadLibrary({ quiet: true });
  });
  window.Project200Books = { openBible };
})();
