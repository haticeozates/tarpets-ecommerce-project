const locale = (language) => (language === "tr" ? "tr-TR" : "en-GB");

// Lira amount in lira units. Whole catalogue prices drop the decimals, totals keep two.
export function formatLira(amount, language, { fixed = false } = {}) {
  const value = Number(amount);
  if (!Number.isFinite(value)) return "—";
  const digits = fixed || !Number.isInteger(value) ? 2 : 0;
  return new Intl.NumberFormat(locale(language), { minimumFractionDigits: digits, maximumFractionDigits: 2 }).format(value) + "₺";
}

export const formatMinor = (minor, language) => formatLira(Number(minor) / 100, language, { fixed: true });

const dateFormat = { day: "2-digit", month: "2-digit", year: "numeric" };
const timeFormat = { hour: "2-digit", minute: "2-digit", hour12: false };

export function formatDate(value, language) {
  return new Intl.DateTimeFormat(locale(language), dateFormat).format(new Date(value));
}

export function formatDateTime(value, language) {
  return new Intl.DateTimeFormat(locale(language), { ...dateFormat, ...timeFormat }).format(new Date(value));
}
