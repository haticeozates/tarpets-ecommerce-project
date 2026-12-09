import { defineConfig, transformWithOxc } from "vite";

function legacyJsx() {
  return {
    name: "tarpets-jsx-in-js",
    enforce: "pre",
    transform(source, id) {
      const file = id.split("?")[0];
      if (file.includes("/src/") && file.endsWith(".js")) {
        return transformWithOxc(source, file + "x", { jsx: { runtime: "automatic" }, sourcemap: true });
      }
    },
  };
}

export default defineConfig({
  plugins: [legacyJsx()],
  optimizeDeps: { rolldownOptions: { moduleTypes: { ".js": "jsx" } } },
  server: {
    host: "127.0.0.1",
    proxy: { "/api": "http://127.0.0.1:8080", "/pets": "http://127.0.0.1:8080" },
  },
  test: { environment: "jsdom", setupFiles: ["./src/setupTests.js"] },
});
