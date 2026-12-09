import { useLanguage } from "../context/LanguageContext";
import { useContext, useEffect, useState } from "react";
import { Alert, Button, Container, Paper, Stack, Typography } from "@mui/material";
import { Link, useSearchParams } from "react-router-dom";
import { AuthContext } from "../context/AuthContext";
import { CartContext } from "../context/CartContext";
import { cartItems, checkoutStorageKey, getCheckout, isSyntheticCheckout, storedCheckout } from "../service/orderService";

export default function Success() {
  const { t } = useLanguage();
  const [query] = useSearchParams();
  const id = query.get("checkout");
  const { user } = useContext(AuthContext);
  const { cart, clearCart } = useContext(CartContext);
  const [checkout, setCheckout] = useState(null);
  const [unavailable, setUnavailable] = useState(false);

  useEffect(() => {
    if (!id || !user) return;
    let stopped = false;
    let timer;
    let attempts = 0;
    async function refresh() {
      try {
        const result = await getCheckout(id);
        if (stopped) return;
        setCheckout(result);
        if (result.state === "PENDING" && ++attempts < 10) timer = setTimeout(refresh, 1200);
      } catch {
        if (!stopped) setUnavailable(true);
      }
    }
    refresh();
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, [id, user]);

  useEffect(() => {
    const saved = storedCheckout();
    if (checkout?.id === id && saved?.checkoutId === id && saved.userId === user?.id) {
      if (checkout.state === "PAID" && saved.fingerprint === JSON.stringify(cartItems(cart))) {
        clearCart();
      }
      if (checkout.state !== "PENDING") {
        sessionStorage.removeItem(checkoutStorageKey);
      }
    }
  }, [checkout, id, user, cart, clearCart]);

  const paid = checkout?.id === id && checkout.state === "PAID" && checkout.orderId;
  return (
    <Container maxWidth="sm" sx={{ py: 5 }}>
      <Paper sx={{ p: { xs: 2, sm: 4 }, borderRadius: 3 }}>
        <Stack spacing={2}>
          <Typography variant="h4" component="h1">{t("Order status")}</Typography>
          {paid ? <Alert severity="success">{isSyntheticCheckout(checkout.mode) ? t("Simulated order confirmed") : t("Order confirmed")} #{checkout.orderId}</Alert>
            : !id || !user || unavailable ? <Alert severity="error">{t("No confirmed checkout could be found.")}</Alert>
            : checkout?.state === "EXPIRED" ? <Alert severity="warning">{t("The reservation expired and stock was released. No order was created.")}</Alert>
            : checkout?.state === "FAILED" ? <Alert severity="warning">{t("Payment failed. No order was created.")}</Alert>
            : <Alert severity="info">{t("Waiting for server confirmation.")}</Alert>}
          <Button component={Link} to={paid ? "/orders" : "/cart"} variant="contained">
            {paid ? t("View my orders") : t("Back to cart")}
          </Button>
        </Stack>
      </Paper>
    </Container>
  );
}
