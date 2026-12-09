import { useEffect, useState } from "react";
import { cartItems, getCartQuote } from "../service/orderService";

export default function useCartQuote(cart) {
  const fingerprint = JSON.stringify(cartItems(cart));
  const [result, setResult] = useState(null);
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    if (fingerprint === "[]") return;
    let active = true;
    getCartQuote(JSON.parse(fingerprint))
      .then(quote => { if (active) setResult({ fingerprint, quote }); })
      .catch(() => { if (active) setResult({ fingerprint, error: true }); });
    return () => { active = false; };
  }, [fingerprint, revision]);
  const refresh = () => {
    setResult(null);
    setRevision(previous => previous + 1);
  };
  return { ...(result?.fingerprint === fingerprint ? result : {}), refresh };
}
