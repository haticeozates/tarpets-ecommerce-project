import { afterEach, expect, test, vi } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import App from "./App";
import Success from "./pages/Success";
import Checkout from "./pages/Checkout";
import { AuthContext } from "./context/AuthContext";
import { CartContext } from "./context/CartContext";
import api from "./api/axios";
import { cartItems, checkoutStorageKey, getCheckout, getOrders, getMyOrders } from "./service/orderService";

vi.mock("./api/axios", () => ({ default: { get: vi.fn().mockResolvedValue({ data: [] }), post: vi.fn() } }));
vi.mock("./service/orderService", async (importOriginal) => {
  const original = await importOriginal();
  return { ...original, getCheckout: vi.fn() };
});

afterEach(() => {
  cleanup();
  sessionStorage.clear();
  localStorage.clear();
  vi.clearAllMocks();
});

test("renders the store navigation and home content", () => {
  render(<App />);
  expect(screen.getByRole("link", { name: "Start Shopping" })).toHaveAttribute("href", "/products");
  expect(screen.getByRole("heading", { name: "Browse by Category" })).toBeVisible();
});

test("checkout sends only product references and quantities", () => {
  expect(cartItems([{ id: 9, price: 999, quantity: 2 }, { id: 2, quantity: 1 }])).toEqual([
    { productId: 2, quantity: 1 }, { productId: 9, quantity: 2 },
  ]);
});

test("an arbitrary return page does not report a successful order", async () => {
  getCheckout.mockRejectedValueOnce(new Error("Unknown checkout"));
  const clearCart = vi.fn();
  render(<MemoryRouter initialEntries={["/success?checkout=unknown"]}>
    <AuthContext.Provider value={{ user: { id: 1 } }}>
      <CartContext.Provider value={{ cart: [], clearCart }}>
        <Success />
      </CartContext.Provider>
    </AuthContext.Provider>
  </MemoryRouter>);
  expect(await screen.findByText("No confirmed checkout could be found.")).toBeVisible();
  expect(clearCart).not.toHaveBeenCalled();
});

test("a server-confirmed synthetic order clears only the associated cart", async () => {
  const cart = [{ id: 9, quantity: 2 }];
  sessionStorage.setItem(checkoutStorageKey, JSON.stringify({
    checkoutId: "confirmed", userId: 1, fingerprint: JSON.stringify(cartItems(cart)),
  }));
  getCheckout.mockResolvedValueOnce({ id: "confirmed", mode: "demo", state: "PAID", orderId: 12 });
  const clearCart = vi.fn();
  render(<MemoryRouter initialEntries={["/success?checkout=confirmed"]}>
    <AuthContext.Provider value={{ user: { id: 1 } }}>
      <CartContext.Provider value={{ cart, clearCart }}>
        <Success />
      </CartContext.Provider>
    </AuthContext.Provider>
  </MemoryRouter>);
  expect(await screen.findByText("Simulated order confirmed #12")).toBeVisible();
  expect(clearCart).toHaveBeenCalledOnce();
});

test("an expired reservation preserves the cart and cannot be presented as paid", async () => {
  const cart = [{ id: 9, quantity: 2 }];
  sessionStorage.setItem(checkoutStorageKey, JSON.stringify({
    checkoutId: "expired", userId: 1, fingerprint: JSON.stringify(cartItems(cart)),
  }));
  getCheckout.mockResolvedValueOnce({ id: "expired", mode: "demo", state: "EXPIRED" });
  const clearCart = vi.fn();
  render(<MemoryRouter initialEntries={["/success?checkout=expired"]}>
    <AuthContext.Provider value={{ user: { id: 1 } }}>
      <CartContext.Provider value={{ cart, clearCart }}>
        <Success />
      </CartContext.Provider>
    </AuthContext.Provider>
  </MemoryRouter>);
  expect(await screen.findByText(/reservation expired/)).toBeVisible();
  expect(screen.queryByText(/order confirmed/)).not.toBeInTheDocument();
  expect(clearCart).not.toHaveBeenCalled();
  expect(sessionStorage.getItem(checkoutStorageKey)).toBeNull();
});

test("order history requests the authenticated user's scope", async () => {
  await getOrders({ id: 42, role: "USER" });
  expect(api.get).toHaveBeenLastCalledWith("/api/orders/user/42");
  await getOrders({ id: 7, role: "ADMIN" });
  expect(api.get).toHaveBeenLastCalledWith("/api/orders");
  await getMyOrders(7);
  expect(api.get).toHaveBeenLastCalledWith("/api/orders/user/7");
});

test("the Turkish storefront selection is persisted", async () => {
  const { fireEvent } = await import("@testing-library/react");
  render(<App />);
  fireEvent.click(screen.getByRole("button", { name: "Open navigation menu" }));
  fireEvent.click(await screen.findByRole("menuitem", { name: "Türkçe" }));
  expect(screen.getByRole("heading", { name: "Kategoriye göre keşfet" })).toBeVisible();
  expect(document.documentElement.lang).toBe("tr");
  expect(localStorage.getItem("tarpets-language")).toBe("tr");
});


test("pending cloud checkout resumes even when the reservation makes the fresh quote unavailable", async () => {
  const cart = [{ id: 15, quantity: 1 }];
  sessionStorage.setItem(checkoutStorageKey, JSON.stringify({
    checkoutId: "pending", requestId: "saved-request", userId: 1,
    fingerprint: JSON.stringify(cartItems(cart)),
  }));
  api.get.mockResolvedValueOnce({ data: { mode: "cloud-demo" } });
  api.post.mockRejectedValueOnce({ response: { status: 409 } });
  getCheckout.mockResolvedValueOnce({
    id: "pending", mode: "cloud-demo", state: "PENDING",
    subtotalMinor: 39900, shippingMinor: 2990, totalMinor: 42890,
  });
  render(<MemoryRouter initialEntries={["/checkout"]}>
    <AuthContext.Provider value={{ user: { id: 1 } }}>
      <CartContext.Provider value={{ cart }}>
        <Checkout />
      </CartContext.Provider>
    </AuthContext.Provider>
  </MemoryRouter>);
  expect(await screen.findByRole("button", { name: "Simulate successful payment" })).toBeEnabled();
  expect(screen.queryByText(/could not quote/i)).not.toBeInTheDocument();
  expect(getCheckout).toHaveBeenCalledWith("pending");
  expect(api.post).toHaveBeenCalledExactlyOnceWith("/api/cart-quote", { items: cartItems(cart) });
});

test("consecutive page changes survive a scrollTo that returns a Promise", async () => {
  const scroll = vi.spyOn(window, "scrollTo").mockImplementation(() => Promise.resolve());
  const errors = vi.spyOn(console, "error").mockImplementation(() => {});
  window.history.pushState({}, "", "/");
  const { default: userEvent } = await import("@testing-library/user-event");
  render(<App />);
  for (const name of ["Products", "Home", "Products", "Home"]) {
    userEvent.click(screen.getAllByRole("link", { name })[0]);
    expect(await screen.findByRole("banner")).toBeVisible();
  }
  expect(screen.getByRole("banner")).toBeVisible();
  expect(scroll).toHaveBeenCalled();
  expect(errors.mock.calls.flat().join(" ")).not.toMatch(/destroy|must not return anything/);
  scroll.mockRestore();
  errors.mockRestore();
});

test("money and dates follow the selected language", async () => {
  const { formatLira, formatMinor, formatDateTime, formatDate } = await import("./format");
  expect(formatLira(399, "en")).toBe("399₺");
  expect(formatLira(29.9, "tr")).toBe("29,90₺");
  expect(formatMinor(25390, "en")).toBe("253.90₺");
  expect(formatMinor(25390, "tr")).toBe("253,90₺");
  expect(formatDateTime("2026-12-08T11:32:00Z", "en")).toMatch(/^\d{2}\/\d{2}\/2026, \d{2}:\d{2}$/);
  expect(formatDate("2026-12-08T11:32:00Z", "tr")).toMatch(/^\d{2}\.\d{2}\.2026$/);
});

test("the checkout summary shows a total row in the selected language", async () => {
  localStorage.setItem("tarpets-language", "tr");
  const { default: QuoteSummary } = await import("./components/QuoteSummary");
  const { LanguageProvider } = await import("./context/LanguageContext");
  render(<LanguageProvider><QuoteSummary quote={{ subtotalMinor: 22400, shippingMinor: 2990, totalMinor: 25390 }} /></LanguageProvider>);
  expect(screen.getByText("Ara toplam")).toBeVisible();
  expect(screen.getByText("253,90₺")).toBeVisible();
});
