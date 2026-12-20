const state = { trip: null, surpriseVariant: 0 };
const $ = (selector) => document.querySelector(selector);

function showNotice(selector, text) { $(selector).textContent = text || ''; }

function renderTrip(trip) {
  $('#trip-title').textContent = `${trip.destination} · ${trip.startDate} — ${trip.endDate}`;
  $('#trip-meta').innerHTML = [
    `${trip.travelers} путешественника`, `${trip.budget} ${trip.currency}`, trip.interests.join(' · ') || 'интересы не указаны',
  ].map((value) => `<span>${escapeHtml(value)}</span>`).join('');
  $('#itinerary').innerHTML = trip.itinerary.map((day) => `
    <section class="day"><h3>День ${day.day} · ${escapeHtml(day.title)}</h3>
      ${day.activities.map((activity) => `<article class="activity"><span class="activity-dot"></span><div><strong>${escapeHtml(activity.name)}</strong><small>${escapeHtml(activity.description)} · ${activity.durationMinutes} мин · ${activity.estimatedCost} ${trip.currency}</small></div></article>`).join('')}
    </section>`).join('');
}

function renderSurprise(plan) {
  $('#surprise').innerHTML = `<div class="surprise-card"><div class="surprise-card-top"><div><div class="eyebrow">День ${plan.day} · ${escapeHtml(plan.mood)}</div><h2>${escapeHtml(plan.title)}</h2><p>${escapeHtml(plan.subtitle)}</p></div><strong>${Math.round(plan.totalCost)} EUR</strong></div><div class="surprise-stops">${plan.activities.map((item, index) => `<div class="surprise-stop"><span>${index + 1}</span><div><strong>${escapeHtml(item.name)}</strong><small>${item.durationMinutes} мин · ${item.estimatedCost} EUR</small></div></div>`).join('')}</div><p class="surprise-why">${escapeHtml(plan.why)}</p><p class="surprise-rain"><strong>План B:</strong> ${escapeHtml(plan.rainPlan)}</p><button class="button secondary" id="reroll-button" type="button">Другой сюрприз ↻</button></div>`;
  $('#surprise').hidden = false;
  $('#reroll-button').addEventListener('click', () => loadSurprise(true));
}

async function loadSurprise(next = false) {
  if (!state.trip) return;
  if (next) state.surpriseVariant += 1;
  const button = $('#surprise-button'); button.disabled = true; button.textContent = 'Собираю…';
  try { renderSurprise(await request(`/api/tripmate/trips/${encodeURIComponent(state.trip.id)}/surprise`, { method: 'POST', body: JSON.stringify({ variant: state.surpriseVariant }) })); }
  catch (error) { showNotice('#chat-notice', `Не удалось собрать сюрприз: ${error.message}`); }
  finally { button.disabled = false; button.textContent = 'Удиви меня ✨'; }
}

function addBubble(role, text) {
  const node = document.createElement('div'); node.className = `bubble ${role}`; node.textContent = text; $('#conversation').append(node); node.scrollIntoView({ block: 'nearest' });
}

function renderSources(sources) {
  if (!sources?.length) { $('#sources').hidden = true; return; }
  $('#sources').hidden = false;
  $('#source-list').innerHTML = sources.map((source) => `<div class="source"><strong>${escapeHtml(source.title)}</strong>${escapeHtml(source.excerpt)}</div>`).join('');
}

function renderTools(toolCalls) {
  if (!toolCalls?.length) { $('#tools').hidden = true; return; }
  $('#tools').hidden = false;
  $('#tool-list').innerHTML = toolCalls.map((call) => `<div class="tool-row"><div><strong>${escapeHtml(call.name)} · ${escapeHtml(call.status)}</strong><small>${escapeHtml(call.result)}</small></div></div>`).join('');
}

function renderConfirmation(action) {
  const box = $('#confirmation');
  box.hidden = !action;
  if (action) { $('#confirmation-text').textContent = `TripMate хочет ${action.summary}. Изменения ещё не сохранены.`; box.dataset.confirmationId = action.confirmationId; }
  else delete box.dataset.confirmationId;
}

function applyAssistantResponse(response) {
  state.trip = response.trip;
  renderTrip(state.trip);
  addBubble('assistant', response.answer);
  renderSources(response.sources);
  renderTools(response.toolCalls);
  renderConfirmation(response.pendingAction);
  showNotice('#chat-notice', response.usedFallback ? 'Агент работает в offline fallback.' : `Агент использовал модель: ${response.model}`);
}

function escapeHtml(value) { return String(value ?? '').replace(/[&<>'"]/g, (char) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', "'": '&#39;', '"': '&quot;' }[char])); }

async function request(path, options = {}) {
  const response = await fetch(path, { headers: { 'Content-Type': 'application/json' }, ...options });
  const body = await response.json();
  if (!response.ok) throw new Error(body.error || `HTTP ${response.status}`);
  return body;
}

$('#trip-form').addEventListener('submit', async (event) => {
  event.preventDefault(); const form = new FormData(event.currentTarget); const button = event.currentTarget.querySelector('button'); button.disabled = true; showNotice('#setup-notice', 'Создаю маршрут…');
  try {
    state.trip = await request('/api/tripmate/trips', { method: 'POST', body: JSON.stringify({ destination: form.get('destination'), startDate: form.get('startDate'), endDate: form.get('endDate'), travelers: Number(form.get('travelers')), budget: Number(form.get('budget')), interests: String(form.get('interests')).split(',').map((item) => item.trim()).filter(Boolean) }) });
    renderTrip(state.trip); $('#workspace').hidden = false; $('#setup-card').hidden = true; showNotice('#setup-notice', '');
  } catch (error) { showNotice('#setup-notice', `Не удалось создать поездку: ${error.message}`); } finally { button.disabled = false; }
});

$('#chat-form').addEventListener('submit', async (event) => {
  event.preventDefault(); if (!state.trip) return; const input = $('#message'); const message = input.value.trim(); if (!message) return; const button = event.currentTarget.querySelector('button'); addBubble('user', message); input.value = ''; button.disabled = true; showNotice('#chat-notice', 'TripMate ищет подходящий контекст…');
  try { const response = await request(`/api/tripmate/trips/${encodeURIComponent(state.trip.id)}/assistant`, { method: 'POST', body: JSON.stringify({ message }) }); applyAssistantResponse(response); }
  catch (error) { addBubble('assistant', `Не удалось обработать запрос: ${error.message}`); showNotice('#chat-notice', ''); } finally { button.disabled = false; }
});

$('#confirm-button').addEventListener('click', async () => {
  const confirmationId = $('#confirmation').dataset.confirmationId; if (!confirmationId) return; const button = $('#confirm-button'); button.disabled = true; showNotice('#chat-notice', 'Сохраняю изменение маршрута…');
  try { applyAssistantResponse(await request('/api/tripmate/confirm', { method: 'POST', body: JSON.stringify({ confirmationId }) })); }
  catch (error) { showNotice('#chat-notice', `Не удалось подтвердить действие: ${error.message}`); } finally { button.disabled = false; }
});

$('#cancel-button').addEventListener('click', () => renderConfirmation(null));

$('#surprise-button').addEventListener('click', () => loadSurprise());

document.querySelectorAll('[data-prompt]').forEach((button) => button.addEventListener('click', () => { $('#message').value = button.dataset.prompt; $('#message').focus(); }));

request('/api/tripmate/health').then((health) => { $('#health').textContent = `API online · ${health.version}`; }).catch(() => { $('#health').textContent = 'API недоступен'; });

