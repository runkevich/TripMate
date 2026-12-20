import { createTripMateApi } from '@tripmate/api-client';
import type { CreateTripRequest, TripMateSurprisePlan, TripMateTrip } from '@tripmate/contracts';
import './style.css';

const api = createTripMateApi(import.meta.env.VITE_API_URL ?? '');
const app = document.querySelector<HTMLDivElement>('#app')!;
let trip: TripMateTrip | null = null;

app.innerHTML = `
  <main class="shell"><header><small>AI ADVENT · ДЕНЬ 35</small><h1>TripMate</h1><p>План поездки и агент, который умеет действовать.</p></header>
  <section class="card" id="setup"><h2>Новая поездка</h2><form id="trip-form"><div class="grid">
    <label>Куда<input name="destination" value="Прага" required></label><label>Даты<input name="startDate" type="date" value="2027-05-14" required><input name="endDate" type="date" value="2027-05-17" required></label>
    <label>Путешественников<input name="travelers" type="number" value="2" min="1" required></label><label>Бюджет<input name="budget" type="number" value="600" min="0" required></label>
    <label>Интересы<input name="interests" value="архитектура, музеи, прогулки"></label></div><button>Создать маршрут</button><p id="status"></p></form></section>
  <section class="card" id="trip" hidden><h2 id="trip-title"></h2><div id="itinerary"></div><div class="surprise-launch"><div><small class="label">РЕЖИМ СЮРПРИЗА</small><h2>Куда занесёт сегодня?</h2><p>TripMate соберёт маленькое приключение из вашего маршрута.</p></div><button id="surprise-button">Удиви меня ✨</button></div><div id="surprise" hidden></div><hr><h2>Спросить TripMate</h2><form id="chat-form"><textarea id="message" placeholder="Что делать, если начнётся дождь?" required></textarea><button>Спросить</button></form><div id="answer"></div><button id="confirm" hidden>Подтвердить изменение</button></section></main>`;

function renderTrip(value: TripMateTrip) {
  document.querySelector('#trip-title')!.textContent = `${value.destination} · ${value.startDate} — ${value.endDate}`;
  document.querySelector('#itinerary')!.innerHTML = value.itinerary.map((day) => `<article><h3>День ${day.day} · ${day.title}</h3>${day.activities.map((item) => `<p><strong>${item.name}</strong><br><small>${item.description} · ${item.estimatedCost} ${value.currency}</small></p>`).join('')}</article>`).join('');
}

function renderSurprise(plan: TripMateSurprisePlan) {
  document.querySelector('#surprise')!.innerHTML = `<article class="surprise-card"><div class="surprise-top"><div><small class="label">ДЕНЬ ${plan.day} · ${plan.mood.toUpperCase()}</small><h2>${plan.title}</h2><p>${plan.subtitle}</p></div><strong>${Math.round(plan.totalCost)} EUR</strong></div><div class="surprise-route">${plan.activities.map((item, index) => `<div class="stop"><span>${index + 1}</span><div><strong>${item.name}</strong><small>${item.durationMinutes} мин · ${item.estimatedCost} EUR</small></div></div>`).join('')}</div><p class="why">${plan.why}</p><p class="rain"><strong>План B:</strong> ${plan.rainPlan}</p><button class="secondary" id="reroll">Другой сюрприз ↻</button></article>`;
  document.querySelector('#surprise')!.removeAttribute('hidden');
  document.querySelector<HTMLButtonElement>('#reroll')!.addEventListener('click', () => loadSurprise(true));
}

let surpriseVariant = 0;
async function loadSurprise(next = false) {
  if (!trip) return;
  if (next) surpriseVariant += 1;
  const button = document.querySelector<HTMLButtonElement>('#surprise-button')!;
  button.disabled = true; button.textContent = 'Собираю…';
  try { renderSurprise(await api.surprise(trip.id, { variant: surpriseVariant })); }
  catch (error) { document.querySelector('#answer')!.textContent = (error as Error).message; }
  finally { button.disabled = false; button.textContent = 'Удиви меня ✨'; }
}

document.querySelector<HTMLFormElement>('#trip-form')!.addEventListener('submit', async (event) => {
  event.preventDefault(); const form = new FormData(event.currentTarget as HTMLFormElement); const payload: CreateTripRequest = { destination: String(form.get('destination')), startDate: String(form.get('startDate')), endDate: String(form.get('endDate')), travelers: Number(form.get('travelers')), budget: Number(form.get('budget')), interests: String(form.get('interests')).split(',').map((item) => item.trim()).filter(Boolean) };
  try { trip = await api.createTrip(payload); renderTrip(trip); document.querySelector('#setup')!.setAttribute('hidden', 'true'); document.querySelector('#trip')!.removeAttribute('hidden'); }
  catch (error) { document.querySelector('#status')!.textContent = (error as Error).message; }
});

document.querySelector<HTMLFormElement>('#chat-form')!.addEventListener('submit', async (event) => {
  event.preventDefault(); if (!trip) return; const input = document.querySelector<HTMLTextAreaElement>('#message')!; const answer = document.querySelector('#answer')!; answer.textContent = 'Ищу подходящие места…';
  try { const result = await api.assistant(trip.id, { message: input.value }); trip = result.trip; renderTrip(trip); answer.textContent = result.pendingAction ? `${result.answer}\n\n${result.pendingAction.summary}. Изменения ещё не сохранены.` : result.answer; const confirm = document.querySelector<HTMLButtonElement>('#confirm')!; confirm.hidden = !result.pendingAction; if (result.pendingAction) confirm.dataset.confirmationId = result.pendingAction.confirmationId; } catch (error) { answer.textContent = (error as Error).message; }
});

document.querySelector<HTMLButtonElement>('#surprise-button')!.addEventListener('click', () => loadSurprise());

document.querySelector<HTMLButtonElement>('#confirm')!.addEventListener('click', async (event) => {
  const button = event.currentTarget as HTMLButtonElement; const id = button.dataset.confirmationId; if (!id) return; button.disabled = true;
  try { const result = await api.confirm(id); trip = result.trip; renderTrip(trip); document.querySelector('#answer')!.textContent = result.answer; button.hidden = true; } catch (error) { document.querySelector('#answer')!.textContent = (error as Error).message; } finally { button.disabled = false; }
});

