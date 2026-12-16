import { createClient, type SupabaseClient } from "@supabase/supabase-js";

/**
 * Supabase bağlantı bilgileri yalnızca ortam değişkenlerinden okunur.
 *
 * `VITE_SUPABASE_URL` ve `VITE_SUPABASE_ANON_KEY` tanımlı değilse istemci
 * oluşturulmaz; arayüz anlaşılır bir yapılandırma hatası gösterir.
 *
 * Yalnızca herkese açık anon/publishable anahtar kullanılır.
 * `service_role` anahtarı istemci tarafında asla kullanılmaz.
 */
const supabaseUrl = import.meta.env.VITE_SUPABASE_URL?.trim();
const supabaseAnonKey = import.meta.env.VITE_SUPABASE_ANON_KEY?.trim();

export const isSupabaseConfigured = Boolean(supabaseUrl && supabaseAnonKey);

export const supabase: SupabaseClient | null = isSupabaseConfigured
  ? createClient(supabaseUrl as string, supabaseAnonKey as string, {
      auth: {
        persistSession: true,
        autoRefreshToken: true,
        detectSessionInUrl: false
      }
    })
  : null;
