import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig({
  plugins: [react()],
  server: {
    // In development, /api calls go to the Spring Boot server, so no CORS setup is needed locally.
    proxy: { "/api": "http://localhost:8080" },
  },
});
