import { useLanguage } from "../context/LanguageContext";
import { formatMinor } from "../format";

export const formatMoney = formatMinor;

export default function QuoteSummary({ quote }) {
  const { t, language } = useLanguage();
  return <dl className="quote-summary">
    <div><dt>{t("Subtotal")}</dt><dd>{formatMinor(quote.subtotalMinor, language)}</dd></div>
    <div><dt>{t("Shipping")}</dt><dd>{quote.shippingMinor ? formatMinor(quote.shippingMinor, language) : t("Free")}</dd></div>
    <div className="quote-summary-total"><dt>{t("Total")}</dt><dd>{formatMinor(quote.totalMinor, language)}</dd></div>
  </dl>;
}
