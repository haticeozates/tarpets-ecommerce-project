import api from "../api/axios";

export async function getOrders(user) {
  const route = user.role === "ADMIN" ? "/api/orders" : `/api/orders/user/${user.id}`;
  const { data } = await api.get(route);
  return data;
}

export async function getMyOrders(userId) {
  return (await api.get(`/api/orders/user/${userId}`)).data;
}

export async function getCheckoutConfig() {
  return (await api.get("/api/checkout-mode")).data;
}

export async function getCheckoutMode() {
  return (await getCheckoutConfig()).mode;
}

export async function createCheckoutSession(requestId, items, expectedTotalMinor) {
  return (await api.post("/api/create-checkout-session", { requestId, items, expectedTotalMinor })).data;
}

export function isSyntheticCheckout(mode) {
  return mode === "demo" || mode === "cloud-demo";
}

export async function getCheckout(id) {
  return (await api.get(`/api/checkout/${id}`)).data;
}

export async function simulateCheckout(id, paid) {
  return (await api.post(`/api/checkout/${id}/simulate`, { paid })).data;
}

export function cartItems(cart) {
  return cart.map(({ id, quantity }) => ({ productId: id, quantity }))
    .sort((left, right) => left.productId - right.productId);
}

export const checkoutStorageKey = "tarpets-checkout";

export function storedCheckout() {
  try {
    return JSON.parse(sessionStorage.getItem(checkoutStorageKey));
  } catch {
    return null;
  }
}

export async function getCartQuote(items) {
  return (await api.post("/api/cart-quote", { items })).data;
}
