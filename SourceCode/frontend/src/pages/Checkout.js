import { useLanguage } from "../context/LanguageContext";
import { useContext, useEffect, useState } from "react";
import { Alert, Button, CircularProgress, Container, Paper, Stack, Typography } from "@mui/material";
import { EmbeddedCheckout, EmbeddedCheckoutProvider } from "@stripe/react-stripe-js";
import { loadStripe } from "@stripe/stripe-js/pure";
import QuoteSummary from "../components/QuoteSummary";
import useCartQuote from "../hooks/useCartQuote";
import { Link, useNavigate } from "react-router-dom";
import { AuthContext } from "../context/AuthContext";
import { CartContext } from "../context/CartContext";
import { cartItems, checkoutStorageKey, createCheckoutSession, getCheckout, getCheckoutMode, isSyntheticCheckout, simulateCheckout, storedCheckout } from "../service/orderService";

export default function Checkout() {
  const { t } = useLanguage();
  const { user } = useContext(AuthContext);
  const { cart } = useContext(CartContext);
  const navigate = useNavigate();
  const [mode, setMode] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [checkout, setCheckout] = useState(null);
  const [stripe, setStripe] = useState(null);
  const { quote, error: quoteError, refresh } = useCartQuote(cart);
  const [restoring, setRestoring] = useState(false);
  const fingerprint = JSON.stringify(cartItems(cart));
  const stripeKey = import.meta.env.VITE_STRIPE_TEST_PUBLIC_KEY;

  useEffect(() => {
    let active = true;
    getCheckoutMode().then((value) => { if (active) setMode(value); })
      .catch(() => { if (active) setMode("unavailable"); });
    return () => { active = false; };
  }, []);

  useEffect(() => {
    const saved = storedCheckout();
    if (!mode || !user || saved?.userId !== user.id || saved.fingerprint !== fingerprint || !saved.checkoutId
        || !isSyntheticCheckout(mode) && mode !== "stripe-test") return;
    let active = true;
    setRestoring(true);
    getCheckout(saved.checkoutId).then(async result => {
      if (!active) return;
      if (result.state !== "PENDING") {
        navigate(`/success?checkout=${result.id}`);
        return;
      }
      if (result.mode !== mode) return;
      if (result.mode === "stripe-test" && stripeKey?.startsWith("pk_test_")) {
        const resumed = await createCheckoutSession(saved.requestId, JSON.parse(fingerprint));
        if (!active) return;
        if (resumed.state !== "PENDING") {
          navigate(`/success?checkout=${resumed.id}`);
          return;
        }
        setCheckout(resumed);
        setStripe(loadStripe(stripeKey));
      } else {
        setCheckout(result);
      }
    }).catch(error => {
      if (!active) return;
      if (error.response?.status === 404) sessionStorage.removeItem(checkoutStorageKey);
      else setError(t("Checkout could not start. Check stock and try again."));
    }).finally(() => { if (active) setRestoring(false); });
    return () => { active = false; };
  }, [mode, user, fingerprint, stripeKey, navigate, t]);

  async function start() {
    const items = cartItems(cart);
    const saved = storedCheckout();
    const record = saved?.userId === user.id && saved.fingerprint === fingerprint
      ? saved : { userId: user.id, fingerprint, requestId: crypto.randomUUID() };
    setBusy(true);
    setError("");
    sessionStorage.setItem(checkoutStorageKey, JSON.stringify(record));
    try {
      const result = await createCheckoutSession(record.requestId, items, quote.totalMinor);
      sessionStorage.setItem(checkoutStorageKey, JSON.stringify({ ...record, checkoutId: result.id }));
      if (result.state !== "PENDING") {
        navigate(`/success?checkout=${result.id}`);
        return;
      }
      setCheckout(result);
      if (result.mode === "stripe-test") {
        setStripe(loadStripe(stripeKey));
      }
    } catch (error) {
      if (error.response?.status === 409) {
        refresh();
        setError(t("Cart changed. Review the updated totals before continuing."));
      } else if (error.response?.status === 429) {
        setError(t("Checkout limit reached. Try again later."));
      } else {
        setError(t("Checkout could not start. Check stock and try again."));
      }
    } finally {
      setBusy(false);
    }
  }

  async function finishDemo(paid) {
    setBusy(true);
    setError("");
    try {
      const result = await simulateCheckout(checkout.id, paid);
      navigate(`/success?checkout=${result.id}`);
    } catch {
      setError(t("Could not confirm the simulated payment. Try again."));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Container maxWidth="md" sx={{ py: 5 }}>
      <Paper elevation={2} sx={{ p: { xs: 2, sm: 4 }, borderRadius: 3 }}>
        <Stack spacing={2}>
          <Typography component="h1" variant="h4">{t("Checkout")}</Typography>
          {!user ? <Alert severity="info"><Link to="/login">{t("Sign in to continue.")}</Link></Alert>
            : cart.length === 0 ? <Alert severity="info">{t("Your cart is empty.")}</Alert>
            : mode === null ? <CircularProgress size={24} aria-label={t("Loading checkout")} />
            : (!isSyntheticCheckout(mode) && (mode !== "stripe-test" || !stripeKey?.startsWith("pk_test_"))) ?
              <Alert severity="info">{t("Checkout is unavailable in this environment.")}</Alert>
            : (
              <>
                <Alert severity="info">{isSyntheticCheckout(mode) ? t("Simulated checkout. No real payment is taken.")
                  : t("Stripe test mode. No real payment is taken.")}</Alert>
                {error && <Alert severity="error">{error}</Alert>}
                {!checkout && quoteError && <Alert severity="error">{t("Could not quote the cart. Check product availability.")}</Alert>}
                {!checkout && !quote && !quoteError && <p role="status">{t("Checking cart totals…")}</p>}
                {!checkout && <Button variant="contained" onClick={start} disabled={busy || restoring || !quote}>{t("Continue to checkout")}</Button>}
                {(checkout || quote) && <QuoteSummary quote={checkout || quote} />}
                {isSyntheticCheckout(checkout?.mode) && <Typography variant="body2">{t("Stock is reserved for up to 15 minutes.")}</Typography>}
                {isSyntheticCheckout(checkout?.mode) && <Stack direction={{ xs: "column", sm: "row" }} spacing={1}>
                  <Button variant="contained" onClick={() => finishDemo(true)} disabled={busy}>{t("Simulate successful payment")}</Button>
                  <Button variant="outlined" onClick={() => finishDemo(false)} disabled={busy}>{t("Simulate failed payment")}</Button>
                </Stack>}
                {checkout?.mode === "stripe-test" && stripe && checkout.clientSecret && (
                  <EmbeddedCheckoutProvider stripe={stripe} options={{ clientSecret: checkout.clientSecret }}>
                    <EmbeddedCheckout />
                  </EmbeddedCheckoutProvider>
                )}
              </>
            )}
        </Stack>
      </Paper>
    </Container>
  );
}
