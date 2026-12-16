import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  REVIEW_REASON_MAX_LENGTH,
  REVIEW_REASON_TOO_LONG_MESSAGE,
  toReviewRpcErrorMessage
} from "../errors";
import {
  formatDateTime,
  formatRatingStars,
  reviewStatusBadge,
  reviewTargetLabel
} from "../format";
import { supabase } from "../supabase";
import type { ReviewRow } from "../types";

const TARGET_OPTIONS = [
  { value: "all", label: "Tümü" },
  { value: "business", label: "İşletme" },
  { value: "mechanic", label: "Usta" }
] as const;

const STATUS_OPTIONS = [
  { value: "all", label: "Tümü" },
  { value: "visible", label: "Yayında" },
  { value: "hidden", label: "Gizli" }
] as const;

type TargetFilter = (typeof TARGET_OPTIONS)[number]["value"];
type StatusFilter = (typeof STATUS_OPTIONS)[number]["value"];

/**
 * Yönetici değerlendirme moderasyonu listesi ve detay ekranı.
 *
 * Liste `admin_list_reviews` RPC'siyle hedef türü ve durum filtresiyle okunur;
 * gizleme/yeniden yayımlama `admin_set_review_visibility` RPC'siyle yapılır.
 * Yetki kontrolü sunucuda mevcut `is_admin()` fonksiyonuyla zorlanır.
 */
export function ReviewModerationView() {
  const [reviews, setReviews] = useState<ReviewRow[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [targetFilter, setTargetFilter] = useState<TargetFilter>("all");
  const [statusFilter, setStatusFilter] = useState<StatusFilter>("all");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [isActionInProgress, setIsActionInProgress] = useState(false);
  const isActionRunningRef = useRef(false);
  const [actionErrorMessage, setActionErrorMessage] = useState<string | null>(null);
  const [actionInfoMessage, setActionInfoMessage] = useState<string | null>(null);
  const [hideReason, setHideReason] = useState("");

  const loadReviews = useCallback(
    async (options?: { silent?: boolean }): Promise<boolean> => {
      if (!supabase) return false;
      const silent = options?.silent === true;
      if (!silent) {
        setIsLoading(true);
        setErrorMessage(null);
      }

      const { data, error } = await supabase.rpc("admin_list_reviews", {
        p_target_type: targetFilter === "all" ? null : targetFilter,
        p_status: statusFilter === "all" ? null : statusFilter
      });

      if (!silent) setIsLoading(false);

      if (error) {
        if (!silent) {
          setReviews([]);
          setErrorMessage(
            toReviewRpcErrorMessage(
              error,
              "Değerlendirmeler yüklenemedi. Lütfen tekrar deneyin."
            )
          );
        }
        return false;
      }

      setReviews((data ?? []) as ReviewRow[]);
      return true;
    },
    [targetFilter, statusFilter]
  );

  useEffect(() => {
    setSelectedId(null);
    setActionErrorMessage(null);
    setActionInfoMessage(null);
    setHideReason("");
    void loadReviews();
  }, [loadReviews]);

  const selectedReview = useMemo(
    () => reviews.find((review) => review.id === selectedId) ?? null,
    [reviews, selectedId]
  );

  const openDetail = (review: ReviewRow) => {
    setSelectedId(review.id);
    setActionErrorMessage(null);
    setActionInfoMessage(null);
    setHideReason("");
  };

  const backToList = () => {
    if (isActionInProgress) return;
    setSelectedId(null);
    setActionErrorMessage(null);
    setActionInfoMessage(null);
    setHideReason("");
  };

  const runModeration = async (
    review: ReviewRow,
    hidden: boolean,
    reason: string
  ) => {
    if (!supabase || isActionRunningRef.current) return;

    const trimmedReason = reason.trim();
    if (trimmedReason.length > REVIEW_REASON_MAX_LENGTH) {
      setActionErrorMessage(REVIEW_REASON_TOO_LONG_MESSAGE);
      return;
    }

    isActionRunningRef.current = true;
    setIsActionInProgress(true);
    setActionErrorMessage(null);
    setActionInfoMessage(null);

    try {
      const { error } = await supabase.rpc("admin_set_review_visibility", {
        p_review_id: review.id,
        p_hidden: hidden,
        p_reason: hidden && trimmedReason.length > 0 ? trimmedReason : null
      });

      if (error) {
        setActionErrorMessage(
          toReviewRpcErrorMessage(
            error,
            hidden
              ? "Değerlendirme gizlenemedi. Lütfen tekrar deneyin."
              : "Değerlendirme yeniden yayımlanamadı. Lütfen tekrar deneyin."
          )
        );
        if (error.code === "P0002") {
          await loadReviews({ silent: true });
        }
        return;
      }

      const nextHiddenReason = hidden && trimmedReason.length > 0 ? trimmedReason : null;
      setReviews((previous) =>
        previous.map((item) =>
          item.id === review.id
            ? {
                ...item,
                is_hidden: hidden,
                hidden_reason: nextHiddenReason,
                moderated_at: new Date().toISOString()
              }
            : item
        )
      );
      setActionInfoMessage(
        hidden
          ? "Değerlendirme gizlendi; herkese açık listelerde ve puanlarda görünmüyor."
          : "Değerlendirme yeniden yayımlandı."
      );
      setSelectedId(null);
      setHideReason("");
      await loadReviews({ silent: true });
    } finally {
      isActionRunningRef.current = false;
      setIsActionInProgress(false);
    }
  };

  if (selectedId) {
    if (!selectedReview) {
      return (
        <section className="card">
          <div className="state-box">
            <p>Değerlendirme bulunamadı. Liste güncel olmayabilir.</p>
            <button type="button" className="secondary-button" onClick={backToList}>
              Listeye Dön
            </button>
          </div>
        </section>
      );
    }

    const badge = reviewStatusBadge(selectedReview.is_hidden);
    const targetName = selectedReview.target_name?.trim() || "Bilinmeyen hedef";

    return (
      <section className="card detail-view">
        <div className="detail-header">
          <button
            type="button"
            className="back-button"
            onClick={backToList}
            disabled={isActionInProgress}
          >
            ← Listeye Dön
          </button>
        </div>

        <div className="detail-title-row">
          <h2>{targetName}</h2>
          <span className={`status-badge ${badge.className}`}>{badge.label}</span>
        </div>
        <p className="hint-text">
          {reviewTargetLabel(selectedReview.target_type)} değerlendirmesi
        </p>

        <dl className="detail-grid">
          <dt>Hedef Türü</dt>
          <dd>{reviewTargetLabel(selectedReview.target_type)}</dd>
          <dt>Hedef</dt>
          <dd>{targetName}</dd>
          <dt>Yazar</dt>
          <dd>{selectedReview.author_display_name}</dd>
          <dt>Puan</dt>
          <dd>
            <span
              className="review-stars"
              aria-label={`${selectedReview.rating} yıldız`}
            >
              {formatRatingStars(selectedReview.rating)}
            </span>{" "}
            <span>{selectedReview.rating} / 5</span>
          </dd>
          <dt>Yorum</dt>
          <dd>{selectedReview.comment}</dd>
          <dt>Durum</dt>
          <dd>
            <span className={`status-badge ${badge.className}`}>{badge.label}</span>
          </dd>
          <dt>Oluşturulma</dt>
          <dd>{formatDateTime(selectedReview.created_at)}</dd>
          <dt>Son Güncelleme</dt>
          <dd>{formatDateTime(selectedReview.updated_at)}</dd>
          {selectedReview.is_hidden && selectedReview.moderated_at && (
            <>
              <dt>Moderasyon Tarihi</dt>
              <dd>{formatDateTime(selectedReview.moderated_at)}</dd>
            </>
          )}
          {selectedReview.is_hidden && selectedReview.hidden_reason?.trim() && (
            <>
              <dt>Moderasyon Nedeni</dt>
              <dd className="admin-note">{selectedReview.hidden_reason}</dd>
            </>
          )}
        </dl>

        {actionInfoMessage && (
          <p className="success-text" role="status">
            {actionInfoMessage}
          </p>
        )}
        {actionErrorMessage && (
          <p className="error-text" role="alert">
            {actionErrorMessage}
          </p>
        )}

        {selectedReview.is_hidden ? (
          <div className="detail-actions">
            <button
              type="button"
              className="primary-button"
              onClick={() => {
                if (isActionInProgress) return;
                const confirmed = window.confirm(
                  "Bu değerlendirmeyi yeniden yayımlamak istediğinize emin misiniz? " +
                    "Değerlendirme herkese açık listede ve puan ortalamasında tekrar görünür."
                );
                if (!confirmed) return;
                void runModeration(selectedReview, false, "");
              }}
              disabled={isActionInProgress}
            >
              {isActionInProgress ? "İşleniyor..." : "Yeniden Yayımla"}
            </button>
          </div>
        ) : (
          <div className="reject-form">
            <label className="field" htmlFor="review-hide-reason">
              <span>Gizleme Nedeni (isteğe bağlı)</span>
              <textarea
                id="review-hide-reason"
                rows={3}
                maxLength={REVIEW_REASON_MAX_LENGTH}
                value={hideReason}
                onChange={(event) => setHideReason(event.target.value)}
                placeholder="Uygunsuzluk nedenini kısaca yazabilirsiniz."
                disabled={isActionInProgress}
              />
            </label>
            <div className="reject-footer">
              <span className="char-counter">
                {hideReason.length} / {REVIEW_REASON_MAX_LENGTH}
              </span>
              <div className="reject-actions">
                <button
                  type="button"
                  className="danger-button"
                  onClick={() => {
                    if (isActionInProgress) return;
                    if (hideReason.trim().length > REVIEW_REASON_MAX_LENGTH) {
                      setActionErrorMessage(REVIEW_REASON_TOO_LONG_MESSAGE);
                      return;
                    }
                    const confirmed = window.confirm(
                      "Bu değerlendirmeyi gizlemek istediğinize emin misiniz? " +
                        "Gizlenen değerlendirme herkese açık listede ve puan ortalamasında görünmez."
                    );
                    if (!confirmed) return;
                    void runModeration(selectedReview, true, hideReason);
                  }}
                  disabled={
                    isActionInProgress ||
                    hideReason.trim().length > REVIEW_REASON_MAX_LENGTH
                  }
                >
                  {isActionInProgress ? "İşleniyor..." : "Değerlendirmeyi Gizle"}
                </button>
              </div>
            </div>
          </div>
        )}
      </section>
    );
  }

  return (
    <section className="card">
      <div className="list-toolbar">
        <div>
          <h2>Değerlendirmeler</h2>
          {!isLoading && !errorMessage && (
            <p className="hint-text">
              {reviews.length} değerlendirme
              {targetFilter !== "all" && ` · ${reviewTargetLabel(targetFilter)}`}
              {statusFilter !== "all" &&
                ` · ${statusFilter === "hidden" ? "Gizli" : "Yayında"}`}
              {reviews.length > 0 && " · İncelemek için bir satırdaki İncele düğmesini kullanın."}
            </p>
          )}
        </div>
        <div className="review-filters">
          <label className="filter-field">
            <span>Hedef</span>
            <select
              value={targetFilter}
              onChange={(event) => setTargetFilter(event.target.value as TargetFilter)}
              disabled={isLoading}
            >
              {TARGET_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>
          <label className="filter-field">
            <span>Durum</span>
            <select
              value={statusFilter}
              onChange={(event) => setStatusFilter(event.target.value as StatusFilter)}
              disabled={isLoading}
            >
              {STATUS_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>
        </div>
      </div>

      {actionInfoMessage && (
        <p className="success-text" role="status">
          {actionInfoMessage}
        </p>
      )}
      {actionErrorMessage && (
        <p className="error-text" role="alert">
          {actionErrorMessage}
        </p>
      )}

      {isLoading && (
        <div className="state-box">
          <span className="spinner" aria-hidden="true" />
          <p>Değerlendirmeler yükleniyor...</p>
        </div>
      )}

      {!isLoading && errorMessage && (
        <div className="state-box">
          <p className="error-text" role="alert">
            {errorMessage}
          </p>
          <button
            type="button"
            className="secondary-button"
            onClick={() => void loadReviews()}
          >
            Tekrar Dene
          </button>
        </div>
      )}

      {!isLoading && !errorMessage && reviews.length === 0 && (
        <div className="state-box">
          <p>
            {targetFilter === "all" && statusFilter === "all"
              ? "Henüz değerlendirme bulunmuyor."
              : "Seçilen filtrelere uygun değerlendirme bulunmuyor."}
          </p>
        </div>
      )}

      {!isLoading && !errorMessage && reviews.length > 0 && (
        <div className="table-wrapper">
          <table className="applications-table">
            <thead>
              <tr>
                <th>Tür</th>
                <th>Hedef</th>
                <th>Yazar</th>
                <th>Puan</th>
                <th>Yorum</th>
                <th>Durum</th>
                <th>Tarih</th>
                <th>İşlem</th>
              </tr>
            </thead>
            <tbody>
              {reviews.map((review) => {
                const badge = reviewStatusBadge(review.is_hidden);
                const targetName = review.target_name?.trim() || "Bilinmeyen hedef";
                return (
                  <tr key={review.id}>
                    <td data-label="Tür">{reviewTargetLabel(review.target_type)}</td>
                    <td data-label="Hedef" className="cell-strong">
                      {targetName}
                    </td>
                    <td data-label="Yazar">{review.author_display_name}</td>
                    <td data-label="Puan">
                      <span
                        className="review-stars"
                        aria-label={`${review.rating} yıldız`}
                      >
                        {formatRatingStars(review.rating)}
                      </span>
                      <span className="review-rating-number">{review.rating} / 5</span>
                    </td>
                    <td data-label="Yorum" className="review-comment-cell">
                      {review.comment}
                    </td>
                    <td data-label="Durum">
                      <span className={`status-badge ${badge.className}`}>
                        {badge.label}
                      </span>
                    </td>
                    <td data-label="Tarih">{formatDateTime(review.created_at)}</td>
                    <td data-label="İşlem">
                      <button
                        type="button"
                        className="secondary-button"
                        onClick={() => openDetail(review)}
                        aria-label={`${targetName} değerlendirmesini incele`}
                      >
                        İncele
                      </button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
