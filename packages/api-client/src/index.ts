import type {
  ChatRequest,
  ChatResponse,
  AssistantResponse,
  CreateTripRequest,
  HealthResponse,
  TripMateTrip,
  TripMateSurprisePlan,
} from '@tripmate/contracts';

export type TripMateApi = ReturnType<typeof createTripMateApi>;

export function createTripMateApi(baseUrl = '') {
  const request = async <T>(path: string, init?: RequestInit): Promise<T> => {
    const response = await fetch(`${baseUrl.replace(/\/$/, '')}${path}`, {
      ...init,
      headers: { 'Content-Type': 'application/json', ...(init?.headers ?? {}) },
    });
    const body = await response.json();
    if (!response.ok) throw new Error(body.error ?? `TripMate API returned HTTP ${response.status}`);
    return body as T;
  };

  return {
    health: () => request<HealthResponse>('/api/tripmate/health'),
    createTrip: (payload: CreateTripRequest) => request<TripMateTrip>('/api/tripmate/trips', { method: 'POST', body: JSON.stringify(payload) }),
    getTrip: (tripId: string) => request<TripMateTrip>(`/api/tripmate/trips/${encodeURIComponent(tripId)}`),
    surprise: (tripId: string, payload: { variant?: number; day?: number; maxCost?: number } = {}) => request<TripMateSurprisePlan>(`/api/tripmate/trips/${encodeURIComponent(tripId)}/surprise`, { method: 'POST', body: JSON.stringify(payload) }),
    chat: (tripId: string, payload: ChatRequest) => request<ChatResponse>(`/api/tripmate/trips/${encodeURIComponent(tripId)}/chat`, { method: 'POST', body: JSON.stringify(payload) }),
    assistant: (tripId: string, payload: ChatRequest) => request<AssistantResponse>(`/api/tripmate/trips/${encodeURIComponent(tripId)}/assistant`, { method: 'POST', body: JSON.stringify(payload) }),
    confirm: (confirmationId: string) => request<AssistantResponse>('/api/tripmate/confirm', { method: 'POST', body: JSON.stringify({ confirmationId }) }),
  };
}

