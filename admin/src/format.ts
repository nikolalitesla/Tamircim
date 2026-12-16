export interface StatusBadgeInfo {
  label: string;
  className: string;
}

/** Durum kodunu Türkçe etikete ve rozet sınıfına çevirir. */
export function statusBadge(status: string): StatusBadgeInfo {
  switch (status) {
    case "pending":
      return { label: "İnceleme Bekliyor", className: "status-pending" };
    case "under_review":
      return { label: "İnceleniyor", className: "status-review" };
    case "additional_documents_required":
      return { label: "Ek Belge Gerekli", className: "status-additional" };
    case "approved":
      return { label: "Onaylandı", className: "status-approved" };
    case "rejected":
      return { label: "Reddedildi", className: "status-rejected" };
    default:
      // İleride eklenecek bilinmeyen durumlar için güvenli gösterim.
      return { label: status || "Bilinmiyor", className: "status-unknown" };
  }
}

/** Belge MIME türünü kullanıcıya gösterilecek kısa etikete çevirir. */
export function documentTypeLabel(mimeType: string): string {
  switch (mimeType) {
    case "application/pdf":
      return "PDF";
    case "image/jpeg":
      return "JPEG";
    case "image/png":
      return "PNG";
    default:
      return mimeType || "Bilinmiyor";
  }
}

/** Dosya boyutunu okunur biçimde gösterir. */
export function formatFileSize(sizeBytes: number): string {
  if (!Number.isFinite(sizeBytes) || sizeBytes <= 0) {
    return "0 B";
  }
  if (sizeBytes < 1024) {
    return `${Math.round(sizeBytes)} B`;
  }
  if (sizeBytes < 1024 * 1024) {
    return `${(sizeBytes / 1024).toLocaleString("tr-TR", {
      maximumFractionDigits: 1
    })} KB`;
  }
  return `${(sizeBytes / (1024 * 1024)).toLocaleString("tr-TR", {
    maximumFractionDigits: 1
  })} MB`;
}

/** Tarihi kısa biçimde (gg.aa.yyyy) gösterir. */
export function formatDate(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value.slice(0, 10);
  }
  return date.toLocaleDateString("tr-TR", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric"
  });
}

/** Değerlendirme hedef türünü Türkçe etikete çevirir. */
export function reviewTargetLabel(targetType: string): string {
  switch (targetType) {
    case "business":
      return "İşletme";
    case "mechanic":
      return "Usta";
    default:
      return targetType || "Bilinmiyor";
  }
}

/** Değerlendirme görünürlük durumunu rozete çevirir. */
export function reviewStatusBadge(isHidden: boolean): StatusBadgeInfo {
  return isHidden
    ? { label: "Gizli", className: "status-rejected" }
    : { label: "Yayında", className: "status-approved" };
}

/** Puanı 5 yıldızlı metin olarak gösterir. */
export function formatRatingStars(rating: number): string {
  const normalized = Math.max(0, Math.min(5, Math.round(rating)));
  return "★".repeat(normalized) + "☆".repeat(5 - normalized);
}

/** Tarih ve saati (gg.aa.yyyy ss:dd) gösterir. */
export function formatDateTime(value: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value.slice(0, 10);
  }
  return date.toLocaleString("tr-TR", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit"
  });
}
