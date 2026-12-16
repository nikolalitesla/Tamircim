import type { PostgrestError } from "@supabase/supabase-js";

/** Sunucudaki `reject_business_application` kısıtıyla aynı sınır. */
export const ADMIN_NOTE_MAX_LENGTH = 2000;
export const ADMIN_NOTE_TOO_LONG_MESSAGE =
  "Yönetici notu en fazla 2000 karakter olabilir.";
export const DOCUMENTS_NOTE_REQUIRED_MESSAGE =
  "Ek belge talebi için açıklama yazmalısınız.";

/** Sunucudaki `admin_set_review_visibility` kısıtıyla aynı sınır. */
export const REVIEW_REASON_MAX_LENGTH = 500;
export const REVIEW_REASON_TOO_LONG_MESSAGE =
  "Gizleme nedeni en fazla 500 karakter olabilir.";

const PERMISSION_MESSAGE =
  "Bu işlem için yetkiniz yok. Lütfen yönetici hesabıyla giriş yapın.";
const NOT_FOUND_MESSAGE =
  "Başvuru bulunamadı. Liste güncel olmayabilir; lütfen listeye dönüp yenileyin.";
const NOT_ELIGIBLE_STATUS_MESSAGE =
  "Bu başvuru bu işlem için uygun durumda değil. Güncel durumu gösteriliyor.";
const APPROVED_APPLICATION_EXISTS_MESSAGE =
  "Bu kullanıcının zaten onaylanmış bir işletme başvurusu var.";

/**
 * RPC hata kodlarını kullanıcıya gösterilecek Türkçe mesaja çevirir.
 *
 * 42501 → yetki yok, P0002 → başvuru bulunamadı, 22000 → uygun olmayan durum,
 * 22001 → admin notu çok uzun, 22023 → zorunlu açıklama eksik,
 * P0003 → kullanıcının onaylı başvurusu mevcut.
 */
export function toRpcErrorMessage(
  error: Pick<PostgrestError, "code"> | null | undefined,
  fallback: string
): string {
  switch (error?.code) {
    case "42501":
      return PERMISSION_MESSAGE;
    case "P0002":
      return NOT_FOUND_MESSAGE;
    case "22000":
      return NOT_ELIGIBLE_STATUS_MESSAGE;
    case "22001":
      return ADMIN_NOTE_TOO_LONG_MESSAGE;
    case "22023":
      return DOCUMENTS_NOTE_REQUIRED_MESSAGE;
    case "P0003":
      return APPROVED_APPLICATION_EXISTS_MESSAGE;
    default:
      return fallback;
  }
}

/** Değerlendirme moderasyonu RPC hatalarını Türkçe mesaja çevirir. */
export function toReviewRpcErrorMessage(
  error: Pick<PostgrestError, "code"> | null | undefined,
  fallback: string
): string {
  switch (error?.code) {
    case "42501":
      return PERMISSION_MESSAGE;
    case "P0002":
      return "Değerlendirme bulunamadı. Liste güncel olmayabilir; lütfen yenileyin.";
    case "22023":
      return "Girilen moderasyon bilgisi geçersiz. Lütfen tekrar deneyin.";
    default:
      return fallback;
  }
}
