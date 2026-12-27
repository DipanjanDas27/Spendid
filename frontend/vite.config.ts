import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const { SERVER_PORT = '8080' } = loadEnv(mode, '..', 'SERVER_PORT')
  return {
    plugins: [react()],
    server: {
      proxy: {
        '^/actuator/health$': `http://localhost:${SERVER_PORT}`,
        '^/(api|oauth2|login/oauth2)/': `http://localhost:${SERVER_PORT}`,
      },
    },
  }
})
