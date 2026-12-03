import { MaterialCommunityIcons } from '@expo/vector-icons';
import { router, useFocusEffect } from 'expo-router';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import {
  ActivityIndicator,
  Alert,
  Modal,
  Pressable,
  RefreshControl,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';

import { EmptyState, ScreenShell } from '@/components/screen-shell';
import { BrandColors } from '@/constants/brand';
import { useAuth } from '@/features/auth/auth-context';
import { api } from '@/lib/api';
import { completePayment } from '@/lib/payments';

type Facility = {
  id: string;
  code: string;
  name: string;
  sportCode: string;
  sportName: string;
  locationLabel?: string;
  bookingPrice: number;
  termsAndConditions?: string;
  termsAndConditionsKn?: string;
  bufferMinutes?: number;
};

type Sport = { code: string; name: string };

type Slot = {
  id: string;
  startTime: string;
  endTime: string;
  available: number;
};

type SlotQuote = {total: number; tax: number; unitPrice: number};

type Booking = {
  id: string;
  bookingNumber: string;
  sportName: string;
  facilityName: string;
  date: string;
  startTime: string;
  endTime: string;
  status: string;
  paymentOption?: string;
  paymentStatus: string;
};

const terminalStatuses = new Set(['CANCELLED', 'COMPLETED', 'NO_SHOW']);

// Facility schedules are in Asia/Kolkata regardless of the phone's time-zone.
function dateValue(offset: number) {
  return new Date(Date.now() + 330 * 60_000 + offset * 86_400_000).toISOString().slice(0,10);
}

type SelectOption = { value: string; label: string; subtitle?: string };

function SelectField({
  label,
  placeholder,
  value,
  options,
  onChange,
  disabled,
}: {
  label: string;
  placeholder: string;
  value: string;
  options: SelectOption[];
  onChange(value: string): void;
  disabled?: boolean;
}) {
  const {t}=useTranslation();
  const [open, setOpen] = useState(false);
  const selected = options.find((option) => option.value === value);
  return (
    <>
      <Text style={styles.fieldLabel}>{label}</Text>
      <Pressable
        disabled={disabled}
        accessibilityRole="button"
        accessibilityLabel={`${label}: ${selected?.label || placeholder}`}
        accessibilityHint={t("bookings.openChoices")}
        accessibilityState={{disabled: Boolean(disabled)}}
        onPress={() => setOpen(true)}
        style={[styles.selectField, disabled && styles.disabled]}
      >
        <View style={styles.selectCopy}>
          <Text style={[styles.selectValue, !selected && styles.placeholder]}>
            {selected?.label || placeholder}
          </Text>
          {!!selected?.subtitle && <Text style={styles.selectSubtitle}>{selected.subtitle}</Text>}
        </View>
        <MaterialCommunityIcons name="chevron-down" size={24} color={BrandColors.primary} />
      </Pressable>
      <Modal visible={open} transparent animationType="fade" onRequestClose={() => setOpen(false)}>
        <Pressable style={styles.modalBackdrop} onPress={() => setOpen(false)}>
          <View style={styles.optionSheet}>
            <Text style={styles.optionTitle}>{label}</Text>
            <ScrollView>
              {options.map((option) => (
                <Pressable
                  key={option.value}
                  style={[styles.optionRow, option.value === value && styles.optionSelected]}
                  onPress={() => {
                    onChange(option.value);
                    setOpen(false);
                  }}
                >
                  <View style={styles.selectCopy}>
                    <Text style={styles.optionLabel}>{option.label}</Text>
                    {!!option.subtitle && <Text style={styles.selectSubtitle}>{option.subtitle}</Text>}
                  </View>
                  {option.value === value && (
                    <MaterialCommunityIcons name="check-circle" size={22} color={BrandColors.accent} />
                  )}
                </Pressable>
              ))}
            </ScrollView>
          </View>
        </Pressable>
      </Modal>
    </>
  );
}

export default function BookingsScreen() {
  const { t, i18n } = useTranslation();
  const { user } = useAuth();
  const [today, setToday] = useState(() => dateValue(0));
  const dates = useMemo(() => Array.from({ length: 7 }, (_, index) => {
    const value = new Date(today + 'T00:00:00Z');
    value.setUTCDate(value.getUTCDate() + index);
    return value.toISOString().slice(0,10);
  }), [today]);
  const [date, setDate] = useState(() => dateValue(0));
  // Refresh the venue date after midnight when the customer returns to this tab.
  useFocusEffect(useCallback(() => {
    const current = dateValue(0);
    setToday(current);
    setDate(selected => selected < current ? current : selected);
  }, []));
  const [sports, setSports] = useState<Sport[]>([]);
  const [sportCode, setSportCode] = useState('');
  const [facilities, setFacilities] = useState<Facility[]>([]);
  const [facilityId, setFacilityId] = useState('');
  const [termsAccepted, setTermsAccepted] = useState(false);
  const [proof, setProof] = useState<{status:string;reviewNote?:string|null}|null>(null);
  const [slots, setSlots] = useState<Slot[]>([]);
  const [quotes, setQuotes] = useState<Record<string, SlotQuote>>({});
  const [bookings, setBookings] = useState<Booking[]>([]);
  const [loading, setLoading] = useState(false);
  const [searching, setSearching] = useState(false);
  const [processing, setProcessing] = useState('');
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');

  const load = useCallback(async () => {
    if (!user) return;
    setLoading(true);
    setError('');
    try {
      const [availableSports, availableFacilities, myBookings, verification] = await Promise.all([
        api<Sport[]>('/api/v1/public/sports'),
        api<Facility[]>('/api/v1/public/facilities'),
        api<Booking[]>('/api/v1/bookings/me'),
        api<{status:string;reviewNote?:string|null}>('/api/v1/profile/address-proof'),
      ]);
      setSports(availableSports);
      setFacilities(availableFacilities);
      setBookings(myBookings);
      setProof(verification);
      setSportCode((current) => current && availableFacilities.some(item => item.sportCode === current)
        ? current : availableFacilities[0]?.sportCode || availableSports[0]?.code || '');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('common.tryAgain'));
    } finally {
      setLoading(false);
    }
  }, [t, user]);

  // Hosted checkout returns to this route after payment verification. Refresh
  // authoritative booking/payment state every time the customer focuses it.
  useFocusEffect(useCallback(() => {
    void load();
  }, [load]));

  const filteredFacilities = useMemo(
    () => facilities.filter((facility) => facility.sportCode === sportCode),
    [facilities, sportCode],
  );

  useEffect(() => {
    if (!filteredFacilities.some((facility) => facility.id === facilityId)) {
      setFacilityId(filteredFacilities[0]?.id || '');
      setSlots([]);
      setQuotes({});
    }
  }, [facilityId, filteredFacilities]);

  async function findSlots() {
    if (!facilityId) {
      setError(t('bookings.selectFacility'));
      return;
    }
    setSearching(true);
    setError('');
    setMessage('');
    try {
      const result = await api<Slot[]>(
        `/api/v1/public/facilities/${facilityId}/slots?date=${date}`,
      );
      setSlots(result);
      setQuotes({});
      const calculated = result.length ? await api<Record<string, SlotQuote>>("/api/v1/public/pricing/slots/quotes", {method:"POST",body:JSON.stringify({slotIds: result.map(slot=>slot.id)})}) : {};
      setQuotes(calculated);
      if (!result.length) setMessage(t('bookings.noSlots'));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('bookings.loadError'));
    } finally {
      setSearching(false);
    }
  }

  async function book(slotId: string, paymentOption: 'PAY_NOW' | 'PAY_AT_VENUE') {
    if(!proof||!['PENDING','APPROVED'].includes(proof.status)){
      setError(proof?.status==='REJECTED'?t('bookings.proofRejected'):t('bookings.proofRequired'));return;
    }
    if (facilities.find(item => item.id === facilityId)?.termsAndConditions && !termsAccepted) {
      setError(t('bookings.termsRequired')); return;
    }
    if (!quotes[slotId]) { setError(t("bookings.refreshPrices")); return; }
    const key = `${slotId}-${paymentOption}`;
    setProcessing(key);
    setError('');
    setMessage('');
    try {
      const hold = await api<{ id: string }>('/api/v1/bookings/holds', {
        method: 'POST',
        body: JSON.stringify({ slotId, quantity: 1 }),
      });
      const booking = await api<Booking>('/api/v1/bookings/confirm', {
        method: 'POST',
        body: JSON.stringify({ holdId: hold.id, paymentOption, expectedTotalPaise: Math.round(quotes[slotId].total * 100), acceptedTerms: termsAccepted }),
      });

      if (paymentOption === 'PAY_NOW') await completePayment('BOOKING', booking.id);
      const confirmation=paymentOption==='PAY_NOW'
        ? t('bookings.paidSuccess',{number:booking.bookingNumber})
        : t('bookings.venueSuccess',{number:booking.bookingNumber});
      await Promise.all([load(),findSlots()]);
      setMessage(confirmation);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('bookings.bookError'));
    } finally {
      setProcessing('');
    }
  }

  function askCancel(booking: Booking) {
    Alert.alert(
      t('bookings.cancelTitle'),
      t('bookings.cancelQuestion', { number: booking.bookingNumber }),
      [
        { text: t('common.keep'), style: 'cancel' },
        {
          text: t('common.cancelBooking'),
          style: 'destructive',
          onPress: () => void cancelBooking(booking),
        },
      ],
    );
  }

  async function cancelBooking(booking: Booking) {
    setProcessing(`cancel-${booking.id}`);
    setError('');
    try {
      await api(`/api/v1/bookings/${booking.id}/cancel`, { method: 'POST' });
      setMessage(t('bookings.cancelled', { number: booking.bookingNumber }));
      await load();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : t('bookings.cancelError'));
    } finally {
      setProcessing('');
    }
  }

  if (!user) {
    return (
      <ScreenShell title={t('navigation.bookings')}>
        <EmptyState
          icon="calendar-lock"
          title={t('auth.loginRequired')}
          description={t('bookings.loginDescription')}
        />
        <Pressable style={styles.primaryButton} onPress={() => router.push('/login')}>
          <Text style={styles.primaryButtonText}>{t('auth.login')}</Text>
        </Pressable>
      </ScreenShell>
    );
  }

  return (
    <ScreenShell title={t('navigation.bookings')}>
      <ScrollView
        horizontal={false}
        refreshControl={<RefreshControl refreshing={loading} onRefresh={load} />}
      >
        {!!error && <Text accessibilityRole="alert" accessibilityLiveRegion="assertive" style={styles.error}>{error}</Text>}
        {!!message && <Text accessibilityLiveRegion="polite" style={styles.message}>{message}</Text>}

        <Text style={styles.sectionTitle}>{t('bookings.bookFacility')}</Text>
        <Pressable accessibilityRole="button" onPress={()=>router.push('/profile')} disabled={proof?.status==='APPROVED'}
          style={{marginBottom:12,padding:13,borderRadius:10,backgroundColor:proof?.status==='REJECTED'?'#fff0ed':BrandColors.surface,borderWidth:1,borderColor:BrandColors.border}}>
          <Text style={{color:BrandColors.textPrimary}}>
            {!proof?t('bookings.proofChecking'):proof.status==='PENDING'?t('bookings.proofPending'):
              proof.status==='APPROVED'?t('bookings.proofApproved'):
              proof.status==='REJECTED'?t('bookings.proofRejected'):t('bookings.proofRequired')}
          </Text>
          {!!proof?.reviewNote&&proof.status==='REJECTED'&&<Text style={{color:'#9b2810'}}>{proof.reviewNote}</Text>}
        </Pressable>
        {loading && !sports.length ? (
          <ActivityIndicator color={BrandColors.accent} />
        ) : (
          <>
            <SelectField
              label={t('bookings.chooseSport')}
              placeholder={t('bookings.sportPlaceholder')}
              value={sportCode}
              options={sports.map((sport) => ({ value: sport.code, label: t("sports."+sport.code.toLowerCase(),{defaultValue:sport.name}) }))}
              onChange={(value) => {
                setSportCode(value);
                setFacilityId('');
                setSlots([]);
              }}
            />
            <SelectField
              label={t('bookings.chooseFacility')}
              placeholder={t('bookings.facilityPlaceholder')}
              value={facilityId}
              disabled={!sportCode}
              options={filteredFacilities.map((facility) => ({
                value: facility.id,
                label: facility.name,
                subtitle: `₹${Number(facility.bookingPrice).toLocaleString('en-IN')}${facility.locationLabel ? ` · ${facility.locationLabel}` : ''}`,
              }))}
              onChange={(value) => {
                setFacilityId(value);
                setTermsAccepted(false);
                setSlots([]);
              }}
            />
            {!!sportCode && !filteredFacilities.length && (
              <Text style={styles.inlineNotice}>{t('bookings.noFacilities')}</Text>
            )}
          </>
        )}

        <Text style={styles.sectionTitle}>{t('bookings.chooseDate')}</Text>
        <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.horizontal}>
          {dates.map((value) => {
            const parsed = new Date(`${value}T00:00:00`);
            return (
              <Pressable
                key={value}
                onPress={() => {
                  setDate(value);
                  setSlots([]);
                }}
                style={[styles.dateChip, date === value && styles.selectedChip]}
              >
                <Text style={[styles.dateDay, date === value && styles.selectedText]}>
                  {parsed.toLocaleDateString(i18n.language === 'kn' ? 'kn-IN' : 'en-IN', {
                    weekday: 'short',
                  })}
                </Text>
                <Text style={[styles.dateNumber, date === value && styles.selectedText]}>
                  {parsed.getDate()}
                </Text>
              </Pressable>
            );
          })}
        </ScrollView>

        <Pressable
          style={[styles.primaryButton, searching && styles.disabled]}
          disabled={searching}
          onPress={() => void findSlots()}
        >
          {searching ? (
            <ActivityIndicator color="#fff" />
          ) : (
            <Text style={styles.primaryButtonText}>{t('bookings.findSlots')}</Text>
          )}
        </Pressable>

        {!!facilities.find(item => item.id === facilityId)?.termsAndConditions && (
          <Pressable accessibilityRole="checkbox" accessibilityState={{checked:termsAccepted}}
            onPress={() => setTermsAccepted(v => !v)}
            style={{marginTop:14,padding:14,borderRadius:12,backgroundColor:BrandColors.surface,borderWidth:1,borderColor:BrandColors.border}}>
            <Text style={{fontWeight:'900',color:BrandColors.textPrimary}}>{termsAccepted ? '☑' : '☐'} {t('bookings.facilityTerms')}</Text>
            <Text style={{color:BrandColors.textSecondary,marginTop:6,lineHeight:20}}>{i18n.language.startsWith('kn')?(facilities.find(item => item.id === facilityId)?.termsAndConditionsKn||facilities.find(item => item.id === facilityId)?.termsAndConditions):facilities.find(item => item.id === facilityId)?.termsAndConditions}</Text>
            <Text style={{color:BrandColors.textPrimary,marginTop:6}}>{t('bookings.termsAgreement')}</Text>
          </Pressable>
        )}
        {!!slots.length && (
          <>
            <Text style={styles.sectionTitle}>{t('bookings.availableSlots')}</Text>
            <View style={styles.slotList}>
              {slots.map((slot) => (
                <View key={slot.id} style={styles.slotCard}>
                  <View style={styles.slotHeader}>
                    <MaterialCommunityIcons name="clock-outline" size={22} color={BrandColors.primary} />
                    <View style={styles.slotCopy}>
                      <Text style={styles.slotTime}>
                        {slot.startTime.slice(0, 5)}–{slot.endTime.slice(0, 5)}
                      </Text>
                      <Text style={styles.available}>
                        {t('bookings.availableCount', { count: slot.available })}
                      </Text>
                      <Text style={styles.available} accessibilityLabel={quotes[slot.id] ? `Final slot price ₹${quotes[slot.id].total.toFixed(2)} including tax ₹${quotes[slot.id].tax.toFixed(2)}` : "Price unavailable"}>
                        {quotes[slot.id] ? `₹${quotes[slot.id].total.toFixed(2)} (${t("bookings.includingTax")} ₹${quotes[slot.id].tax.toFixed(2)})` : t("bookings.priceUnavailable")}
                      </Text>
                    </View>
                  </View>
                  <View style={styles.actionRow}>
                    <Pressable
                      disabled={!slot.available || !quotes[slot.id] || !!processing}
                      style={[styles.payButton, (!slot.available || !quotes[slot.id] || !!processing) && styles.disabled]}
                      onPress={() => void book(slot.id, 'PAY_NOW')}
                    >
                      {processing === `${slot.id}-PAY_NOW` ? (
                        <ActivityIndicator color="#fff" />
                      ) : (
                        <Text style={styles.payText}>{t('bookings.payNow')}</Text>
                      )}
                    </Pressable>
                    <Pressable
                      disabled={!slot.available || !quotes[slot.id] || !!processing}
                      style={[styles.venueButton, (!slot.available || !quotes[slot.id] || !!processing) && styles.disabled]}
                      onPress={() => void book(slot.id, 'PAY_AT_VENUE')}
                    >
                      {processing === `${slot.id}-PAY_AT_VENUE` ? (
                        <ActivityIndicator color={BrandColors.primary} />
                      ) : (
                        <Text style={styles.venueText}>{t('bookings.payAtVenue')}</Text>
                      )}
                    </Pressable>
                  </View>
                </View>
              ))}
            </View>
          </>
        )}

        <Text style={styles.sectionTitle}>{t('bookings.myBookings')}</Text>
        {!loading && !bookings.length ? (
          <EmptyState
            icon="calendar-clock"
            title={t('bookings.emptyTitle')}
            description={t('bookings.emptyDescription')}
          />
        ) : (
          <View style={styles.bookingList}>
            {bookings.map((booking) => (
              <View key={booking.id} style={styles.bookingCard}>
                <View style={styles.bookingTop}>
                  <View style={styles.bookingCopy}>
                    <Text style={styles.bookingNumber}>{booking.bookingNumber}</Text>
                    <Text style={styles.bookingFacility}>{booking.facilityName}</Text>
                  </View>
                  <Text style={styles.status}>{booking.status.replaceAll('_', ' ')}</Text>
                </View>
                <Text style={styles.bookingMeta}>
                  {booking.sportName} · {booking.date}
                </Text>
                <Text style={styles.bookingMeta}>
                  {booking.startTime.slice(0, 5)}–{booking.endTime.slice(0, 5)} ·{' '}
                  {booking.paymentStatus.replaceAll('_', ' ')}
                </Text>
                {!terminalStatuses.has(booking.status) && (
                  <Pressable
                    disabled={processing === `cancel-${booking.id}`}
                    style={styles.cancelButton}
                    onPress={() => askCancel(booking)}
                  >
                    <Text style={styles.cancelText}>{t('common.cancelBooking')}</Text>
                  </Pressable>
                )}
              </View>
            ))}
          </View>
        )}
      </ScrollView>
    </ScreenShell>
  );
}

const styles = StyleSheet.create({
  fieldLabel: {
    color: BrandColors.textPrimary,
    fontSize: 14,
    fontWeight: '900',
    marginTop: 12,
    marginBottom: 7,
  },
  selectField: {
    minHeight: 58,
    backgroundColor: BrandColors.surface,
    borderWidth: 1,
    borderColor: BrandColors.border,
    borderRadius: 14,
    paddingHorizontal: 15,
    paddingVertical: 10,
    flexDirection: 'row',
    alignItems: 'center',
  },
  selectCopy: { flex: 1 },
  selectValue: { color: BrandColors.textPrimary, fontSize: 16, fontWeight: '800' },
  placeholder: { color: BrandColors.textSecondary, fontWeight: '600' },
  selectSubtitle: { color: BrandColors.textSecondary, fontSize: 12, marginTop: 3 },
  modalBackdrop: {
    flex: 1,
    justifyContent: 'flex-end',
    backgroundColor: 'rgba(20, 28, 13, 0.55)',
  },
  optionSheet: {
    maxHeight: '65%',
    backgroundColor: BrandColors.surface,
    borderTopLeftRadius: 24,
    borderTopRightRadius: 24,
    padding: 20,
    paddingBottom: 34,
  },
  optionTitle: { color: BrandColors.textPrimary, fontSize: 20, fontWeight: '900', marginBottom: 12 },
  optionRow: {
    minHeight: 58,
    borderBottomWidth: 1,
    borderBottomColor: BrandColors.border,
    paddingVertical: 12,
    paddingHorizontal: 8,
    flexDirection: 'row',
    alignItems: 'center',
  },
  optionSelected: { backgroundColor: '#FFF0E7', borderRadius: 10 },
  optionLabel: { color: BrandColors.textPrimary, fontSize: 16, fontWeight: '800' },
  inlineNotice: { color: BrandColors.textSecondary, marginTop: 10 },
  sectionTitle: {
    color: BrandColors.textPrimary,
    fontSize: 18,
    fontWeight: '900',
    marginTop: 22,
    marginBottom: 12,
  },
  horizontal: { marginHorizontal: -2 },
  facilityCard: {
    width: 218,
    backgroundColor: BrandColors.surface,
    borderWidth: 1,
    borderColor: BrandColors.border,
    borderRadius: 17,
    padding: 16,
    marginRight: 11,
  },
  selectedCard: { borderColor: BrandColors.accent, borderWidth: 2 },
  sportLabel: { color: BrandColors.accent, fontSize: 11, fontWeight: '900', letterSpacing: 0.7 },
  facilityName: { color: BrandColors.textPrimary, fontSize: 17, fontWeight: '900', marginTop: 5 },
  facilityMeta: { color: BrandColors.textSecondary, fontSize: 13, marginTop: 8 },
  dateChip: {
    width: 62,
    alignItems: 'center',
    backgroundColor: BrandColors.surface,
    borderWidth: 1,
    borderColor: BrandColors.border,
    borderRadius: 15,
    paddingVertical: 11,
    marginRight: 9,
  },
  selectedChip: { backgroundColor: BrandColors.primary, borderColor: BrandColors.primary },
  dateDay: { color: BrandColors.textSecondary, fontSize: 11, fontWeight: '800' },
  dateNumber: { color: BrandColors.textPrimary, fontSize: 19, fontWeight: '900', marginTop: 3 },
  selectedText: { color: '#fff' },
  primaryButton: {
    backgroundColor: BrandColors.accent,
    minHeight: 50,
    borderRadius: 14,
    alignItems: 'center',
    justifyContent: 'center',
    marginTop: 18,
    paddingHorizontal: 18,
  },
  primaryButtonText: { color: '#fff', fontSize: 15, fontWeight: '900' },
  disabled: { opacity: 0.55 },
  error: { color: '#B42318', backgroundColor: '#FEECEB', borderRadius: 12, padding: 12 },
  message: { color: '#246B3D', backgroundColor: '#E9F7EE', borderRadius: 12, padding: 12 },
  slotList: { gap: 11 },
  slotCard: {
    backgroundColor: BrandColors.surface,
    borderWidth: 1,
    borderColor: BrandColors.border,
    borderRadius: 17,
    padding: 16,
  },
  slotHeader: { flexDirection: 'row', alignItems: 'center' },
  slotCopy: { marginLeft: 10 },
  slotTime: { color: BrandColors.textPrimary, fontSize: 17, fontWeight: '900' },
  available: { color: BrandColors.success, fontSize: 13, marginTop: 2 },
  actionRow: { flexDirection: 'row', gap: 9, marginTop: 14 },
  payButton: {
    flex: 1,
    minHeight: 45,
    borderRadius: 12,
    backgroundColor: '#D23808',
    alignItems: 'center',
    justifyContent: 'center',
  },
  payText: { color: '#fff', fontWeight: '900' },
  venueButton: {
    flex: 1,
    minHeight: 45,
    borderRadius: 12,
    backgroundColor: '#FFF8ED',
    borderWidth: 1,
    borderColor: '#DCCCAD',
    alignItems: 'center',
    justifyContent: 'center',
  },
  venueText: { color: BrandColors.primary, fontWeight: '900' },
  bookingList: { gap: 11 },
  bookingCard: {
    backgroundColor: BrandColors.surface,
    borderWidth: 1,
    borderColor: BrandColors.border,
    borderRadius: 17,
    padding: 16,
  },
  bookingTop: { flexDirection: 'row', justifyContent: 'space-between', gap: 12 },
  bookingCopy: { flex: 1 },
  bookingNumber: { color: BrandColors.accent, fontSize: 12, fontWeight: '900' },
  bookingFacility: { color: BrandColors.textPrimary, fontSize: 17, fontWeight: '900', marginTop: 4 },
  status: {
    color: BrandColors.primary,
    backgroundColor: '#E8F2F8',
    borderRadius: 9,
    paddingHorizontal: 8,
    paddingVertical: 5,
    fontSize: 10,
    fontWeight: '900',
    alignSelf: 'flex-start',
  },
  bookingMeta: { color: BrandColors.textSecondary, fontSize: 13, marginTop: 7 },
  cancelButton: {
    alignSelf: 'flex-start',
    borderWidth: 1,
    borderColor: '#D23808',
    borderRadius: 10,
    paddingHorizontal: 13,
    paddingVertical: 8,
    marginTop: 13,
  },
  cancelText: { color: '#D23808', fontWeight: '900', fontSize: 12 },
});
