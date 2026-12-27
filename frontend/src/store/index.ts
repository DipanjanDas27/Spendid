import { configureStore } from '@reduxjs/toolkit'
import { api } from '../services/api'
export const store = configureStore({
  reducer: { [api.reducerPath]: api.reducer },
  middleware: (g) => g().concat(api.middleware),
  devTools: false,
})
