import { createContext, useEffect, useState } from "react";

export const AuthContext = createContext();

function expiration(token) {
  try {
    const claims = JSON.parse(atob(token.split(".")[1].replaceAll("-", "+").replaceAll("_", "/")));
    return Number(claims.exp) * 1000 || 0;
  } catch {
    return 0;
  }
}

function clearStoredSession() {
  sessionStorage.removeItem("tarpets-session-user");
  sessionStorage.removeItem("tarpets-session-token");
  sessionStorage.removeItem("tarpets-checkout");
}

function storedUser() {
  try {
    const token = sessionStorage.getItem("tarpets-session-token");
    return expiration(token) > Date.now() ? JSON.parse(sessionStorage.getItem("tarpets-session-user")) : null;
  } catch {
    return null;
  }
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(storedUser);
  const [expired, setExpired] = useState(() => {
    const token = sessionStorage.getItem("tarpets-session-token");
    return Boolean(token) && expiration(token) <= Date.now();
  });

  useEffect(() => {
    const token = sessionStorage.getItem("tarpets-session-token");
    if (!token) return;
    const expire = () => {
      clearStoredSession();
      setUser(null);
      setExpired(true);
    };
    const remaining = expiration(token) - Date.now();
    if (remaining <= 0) {
      expire();
      return;
    }
    const timer = setTimeout(expire, remaining);
    window.addEventListener("tarpets-session-expired", expire);
    return () => {
      clearTimeout(timer);
      window.removeEventListener("tarpets-session-expired", expire);
    };
  }, [user]);

  const login = ({ token, ...profile }) => {
    sessionStorage.setItem("tarpets-session-token", token);
    sessionStorage.setItem("tarpets-session-user", JSON.stringify(profile));
    setUser(profile);
    setExpired(false);
  };

  const logout = () => {
    clearStoredSession();
    setUser(null);
    setExpired(false);
  };

  return <AuthContext.Provider value={{ user, login, logout, expired }}>{children}</AuthContext.Provider>;
}
