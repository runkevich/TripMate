import { useState } from 'react';
import { Pressable, SafeAreaView, ScrollView, StyleSheet, Text, TextInput, View } from 'react-native';
import { createTripMateApi } from '@tripmate/api-client';
import type { TripMateSurprisePlan, TripMateTrip } from '@tripmate/contracts';

const api = createTripMateApi(process.env.EXPO_PUBLIC_API_URL ?? 'http://127.0.0.1:8080');

export default function App() {
  const [trip, setTrip] = useState<TripMateTrip | null>(null);
  const [message, setMessage] = useState('Что делать, если начнётся дождь?');
  const [answer, setAnswer] = useState('');
  const [confirmationId, setConfirmationId] = useState<string | null>(null);
  const [surprise, setSurprise] = useState<TripMateSurprisePlan | null>(null);
  const [surpriseVariant, setSurpriseVariant] = useState(0);
  const [busy, setBusy] = useState(false);

  async function createDemoTrip() {
    setBusy(true);
    try { setTrip(await api.createTrip({ destination: 'Прага', startDate: '2027-05-14', endDate: '2027-05-17', travelers: 2, budget: 600, interests: ['архитектура', 'музеи', 'прогулки'] })); }
    catch (error) { setAnswer((error as Error).message); } finally { setBusy(false); }
  }

  async function ask() {
    if (!trip) return; setBusy(true); setAnswer('TripMate ищет подходящий контекст…');
    try { const result = await api.assistant(trip.id, { message }); setTrip(result.trip); setAnswer(result.answer); setConfirmationId(result.pendingAction?.confirmationId ?? null); } catch (error) { setAnswer((error as Error).message); } finally { setBusy(false); }
  }

  async function confirm() {
    if (!confirmationId) return; setBusy(true);
    try { const result = await api.confirm(confirmationId); setTrip(result.trip); setAnswer(result.answer); setConfirmationId(null); } catch (error) { setAnswer((error as Error).message); } finally { setBusy(false); }
  }

  async function getSurprise(next = false) {
    if (!trip) return;
    const variant = next ? surpriseVariant + 1 : surpriseVariant;
    setBusy(true);
    try { setSurprise(await api.surprise(trip.id, { variant })); setSurpriseVariant(variant); }
    catch (error) { setAnswer((error as Error).message); } finally { setBusy(false); }
  }

  return <SafeAreaView style={styles.safe}><ScrollView contentContainerStyle={styles.container}>
    <Text style={styles.eyebrow}>AI ADVENT · ДЕНЬ 35</Text><Text style={styles.title}>TripMate</Text><Text style={styles.subtitle}>Ваш маршрут и агент всегда под рукой.</Text>
    {!trip ? <View style={styles.card}><Text style={styles.heading}>Демо-поездка</Text><Text style={styles.body}>Прага · 14–17 мая · 2 человека · 600 EUR</Text><Pressable disabled={busy} style={styles.button} onPress={createDemoTrip}><Text style={styles.buttonText}>{busy ? 'Создаю…' : 'Создать маршрут'}</Text></Pressable></View> : <>
      <View style={styles.card}><Text style={styles.heading}>{trip.destination}</Text><Text style={styles.body}>{trip.startDate} — {trip.endDate} · {trip.budget} {trip.currency}</Text>{trip.itinerary.map((day) => <View key={day.day} style={styles.day}><Text style={styles.dayTitle}>День {day.day} · {day.title}</Text>{day.activities.map((item) => <Text key={item.id} style={styles.activity}>• {item.name}</Text>)}</View>)}</View>
      <View style={styles.surpriseLaunch}><View style={{ flex: 1 }}><Text style={styles.eyebrow}>РЕЖИМ СЮРПРИЗА</Text><Text style={styles.heading}>Куда занесёт сегодня?</Text><Text style={styles.body}>Маленькое приключение из вашего маршрута.</Text></View><Pressable disabled={busy} style={styles.button} onPress={() => getSurprise()}><Text style={styles.buttonText}>{busy ? 'Собираю…' : 'Удиви меня ✨'}</Text></Pressable></View>
      {surprise ? <View style={styles.surpriseCard}><Text style={styles.eyebrow}>ДЕНЬ {surprise.day} · {surprise.mood.toUpperCase()}</Text><Text style={styles.heading}>{surprise.title}</Text><Text style={styles.body}>{surprise.subtitle}</Text>{surprise.activities.map((item, index) => <View key={item.id} style={styles.stop}><Text style={styles.stopNumber}>{index + 1}</Text><View><Text style={styles.dayTitle}>{item.name}</Text><Text style={styles.body}>{item.durationMinutes} мин · {item.estimatedCost} EUR</Text></View></View>)}<Text style={styles.why}>{surprise.why}</Text><Text style={styles.rain}><Text style={{ fontWeight: '800' }}>План B: </Text>{surprise.rainPlan}</Text><Pressable disabled={busy} style={styles.secondary} onPress={() => getSurprise(true)}><Text style={styles.secondaryText}>Другой сюрприз ↻</Text></Pressable></View> : null}
      <View style={styles.card}><Text style={styles.heading}>Спросить TripMate</Text><TextInput multiline value={message} onChangeText={setMessage} style={styles.input} /><Pressable disabled={busy} style={styles.button} onPress={ask}><Text style={styles.buttonText}>{busy ? 'Думаю…' : 'Спросить'}</Text></Pressable>{answer ? <Text style={styles.answer}>{answer}</Text> : null}{confirmationId ? <Pressable disabled={busy} style={styles.confirm} onPress={confirm}><Text style={styles.confirmText}>Подтвердить изменение маршрута</Text></Pressable> : null}</View>
    </>}
  </ScrollView></SafeAreaView>;
}

const styles = StyleSheet.create({ safe: { flex: 1, backgroundColor: '#f5f7fa' }, container: { padding: 22, gap: 16 }, eyebrow: { color: '#e76f51', fontWeight: '800', letterSpacing: 1.5 }, title: { color: '#102a43', fontSize: 48, fontWeight: '800', marginTop: 6 }, subtitle: { color: '#627d98', fontSize: 17, marginBottom: 8 }, card: { backgroundColor: '#fff', borderColor: '#d9e2ec', borderRadius: 18, borderWidth: 1, padding: 18 }, heading: { color: '#102a43', fontSize: 22, fontWeight: '800' }, body: { color: '#627d98', marginTop: 6 }, day: { borderTopColor: '#d9e2ec', borderTopWidth: 1, marginTop: 14, paddingTop: 12 }, dayTitle: { color: '#102a43', fontWeight: '800' }, activity: { color: '#334e68', marginTop: 8 }, input: { borderColor: '#d9e2ec', borderRadius: 12, borderWidth: 1, color: '#102a43', minHeight: 90, marginTop: 14, padding: 12, textAlignVertical: 'top' }, button: { alignItems: 'center', backgroundColor: '#102a43', borderRadius: 12, marginTop: 16, padding: 13 }, buttonText: { color: '#fff', fontWeight: '800' }, answer: { backgroundColor: '#eef6f5', borderRadius: 12, color: '#102a43', marginTop: 16, padding: 14 }, confirm: { alignItems: 'center', backgroundColor: '#e76f51', borderRadius: 12, marginTop: 12, padding: 13 }, confirmText: { color: '#fff', fontWeight: '800' }, surpriseLaunch: { backgroundColor: '#fff4e8', borderColor: '#f6c99c', borderRadius: 18, borderWidth: 1, padding: 18 }, surpriseCard: { backgroundColor: '#fffaf5', borderColor: '#f6c99c', borderRadius: 18, borderWidth: 1, padding: 18 }, stop: { alignItems: 'center', flexDirection: 'row', gap: 10, marginTop: 14 }, stopNumber: { backgroundColor: '#e76f51', borderRadius: 14, color: '#fff', fontWeight: '800', overflow: 'hidden', padding: 6, textAlign: 'center', width: 16 }, why: { borderTopColor: '#f6c99c', borderTopWidth: 1, color: '#627d98', marginTop: 16, paddingTop: 12 }, rain: { backgroundColor: '#eef6f5', borderRadius: 10, color: '#102a43', marginTop: 12, padding: 10 }, secondary: { alignItems: 'center', borderColor: '#e76f51', borderRadius: 12, borderWidth: 1, marginTop: 12, padding: 13 }, secondaryText: { color: '#e76f51', fontWeight: '800' } });

