import { createContext, useContext, useEffect, useState } from "react";
import { turkish } from "../turkish";

const initial = { language: "en", setLanguage: () => {}, t: (s) => s };
const LanguageContext = createContext(initial);

export function LanguageProvider({ children }) {
  const [language, setLanguage] = useState(() => {
    const requested = new URLSearchParams(window.location.search).get("lang");
    if (requested === "tr" || requested === "en") return requested;
    return localStorage.getItem("tarpets-language") === "tr" ? "tr" : "en";
  });
  useEffect(() => {
    document.documentElement.lang = language;
    localStorage.setItem("tarpets-language", language);
  }, [language]);
  function t(message, values = {}) {
    const translated = language === "tr" && Object.hasOwn(turkish, message) ? turkish[message] : message;
    return translated.replace(/\{(\w+)\}/g, (match, key) => values[key] ?? match);
  }
  return <LanguageContext.Provider value={{ language, setLanguage, t }}>{children}</LanguageContext.Provider>;
}

export function useLanguage() {
  return useContext(LanguageContext);
}
