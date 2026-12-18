import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 개발: `npm run dev`(5173)가 /api·/actuator를 백엔드(8080)로 넘긴다. 같은 출처처럼 보이므로 세션·CSRF 쿠키가 그대로 동작한다.
// 배포: `npm run build` 결과를 Spring Boot 정적 리소스로 넣어 백엔드 하나로 띄운다(PROJECT_SPEC §11).
export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
      '/actuator': 'http://localhost:8080',
    },
  },
  build: {
    outDir: '../backend/src/main/resources/static',
    emptyOutDir: true,
  },
  test: {
    environment: 'happy-dom',
  },
})
