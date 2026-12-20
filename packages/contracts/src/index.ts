export type TripMateActivity = {
  id: string;
  name: string;
  category: string;
  description: string;
  durationMinutes: number;
  estimatedCost: number;
};

export type TripMateDay = {
  day: number;
  title: string;
  activities: TripMateActivity[];
};

export type TripMateSurprisePlan = {
  requestId: string;
  title: string;
  subtitle: string;
  mood: string;
  day: number;
  activities: TripMateActivity[];
  totalCost: number;
  totalMinutes: number;
  budgetShare: number;
  why: string;
  rainPlan: string;
  generatedAt: string;
};

export type TripMateTrip = {
  id: string;
  destination: string;
  startDate: string;
  endDate: string;
  travelers: number;
  budget: number;
  currency: string;
  interests: string[];
  itinerary: TripMateDay[];
  createdAt: string;
};

export type TripMateSource = {
  title: string;
  type: string;
  excerpt: string;
};

export type CreateTripRequest = {
  destination: string;
  startDate: string;
  endDate: string;
  travelers: number;
  budget: number;
  interests: string[];
};

export type ChatRequest = { message: string };

export type ChatResponse = {
  requestId: string;
  answer: string;
  trip: TripMateTrip;
  sources: TripMateSource[];
  model: string;
  usedFallback: boolean;
};

export type TripMateToolCall = {
  name: string;
  arguments: string;
  result: string;
  status: string;
};

export type TripMatePendingAction = {
  confirmationId: string;
  toolName: string;
  summary: string;
  arguments: string;
};

export type AssistantResponse = {
  requestId: string;
  answer: string;
  trip: TripMateTrip;
  toolCalls: TripMateToolCall[];
  pendingAction?: TripMatePendingAction;
  sources: TripMateSource[];
  model: string;
  usedFallback: boolean;
};

export type HealthResponse = { service: string; status: string; version: string };

