import { useCallback, useEffect, useState } from "react";
import {
  ADMIN_NOTE_MAX_LENGTH,
  ADMIN_NOTE_TOO_LONG_MESSAGE,
  toRpcErrorMessage
} from "../errors";
import {
  documentTypeLabel,
  formatDateTime,
  formatFileSize,
  statusBadge
} from "../format";
import { supabase } from "../supabase";
import type { ApplicationDocument, BusinessApplication } from "../types";

const BUSINESS_APPLICATION_DOCUMENTS_BUCKET = "business-application-documents";
const SIGNED_URL_EXPIRES_IN_SECONDS = 60;

type NoteFormMode = "reject" | "request_documents" | null;

interface ApplicationDetailViewProps {
  application: BusinessApplication;
  isSubmitting: boolean;
  errorMessage: string | null;
  infoMessage: string | null;
  onBack: () => void;
  onStartReview: () => void;
  onRequestDocuments: (adminNote: string) => void;
  onApprove: () => void;
  onReject: (adminNote: string | null) => void;
}

/** Tek bir işletme başvurusunun detayı, belgeleri ve durum bazlı işlemleri. */
export function ApplicationDetailView({
  application,
  isSubmitting,
  errorMessage,
  infoMessage,
  onBack,
  onStartReview,
  onRequestDocuments,
  onApprove,
  onReject
}: ApplicationDetailViewProps) {
  const [noteFormMode, setNoteFormMode] = useState<NoteFormMode>(null);
  const [adminNote, setAdminNote] = useState("");
  const [documents, setDocuments] = useState<ApplicationDocument[]>([]);
  const [isLoadingDocuments, setIsLoadingDocuments] = useState(true);
  const [documentsError, setDocumentsError] = useState<string | null>(null);
  const [openingDocumentId, setOpeningDocumentId] = useState<string | null>(null);
  const [documentOpenError, setDocumentOpenError] = useState<string | null>(null);

  const badge = statusBadge(application.status);
  const isPending = application.status === "pending";
  const isUnderReview = application.status === "under_review";
  const isAdditionalDocuments =
    application.status === "additional_documents_required";
  const canReview = isPending || isUnderReview;
  const canRequestDocuments = isPending || isUnderReview;
  const canReject = isPending || isUnderReview || isAdditionalDocuments;
  const hasAnyAction = canReview || canReject;
  const trimmedNote = adminNote.trim();
  const actionButtonsDisabled = isSubmitting || noteFormMode !== null;

  const loadDocuments = useCallback(async () => {
    if (!supabase) {
      setDocuments([]);
      setIsLoadingDocuments(false);
      setDocumentsError("Supabase yapılandırması eksik.");
      return;
    }
    setIsLoadingDocuments(true);
    setDocumentsError(null);
    const { data, error } = await supabase.rpc(
      "admin_list_business_application_documents",
      { p_application_id: application.id }
    );
    setIsLoadingDocuments(false);
    if (error) {
      setDocuments([]);
      setDocumentsError(
        toRpcErrorMessage(error, "Belgeler yüklenemedi. Lütfen tekrar deneyin.")
      );
      return;
    }
    setDocuments((data ?? []) as ApplicationDocument[]);
  }, [application.id]);

  useEffect(() => {
    void loadDocuments();
  }, [loadDocuments]);

  useEffect(() => {
    setNoteFormMode(null);
    setAdminNote("");
    setDocumentOpenError(null);
  }, [application.id, application.status]);

  const openNoteForm = (mode: Exclude<NoteFormMode, null>) => {
    if (isSubmitting) return;
    setAdminNote("");
    setNoteFormMode(mode);
  };

  const closeNoteForm = () => {
    if (isSubmitting) return;
    setNoteFormMode(null);
    setAdminNote("");
  };

  const handleApproveClick = () => {
    if (actionButtonsDisabled) return;
    const confirmed = window.confirm(
      "Bu başvuruyu onaylamak istediğinize emin misiniz? " +
        "Onaylandığında işletme kaydı oluşturulur ve yayına alınır."
    );
    if (!confirmed) return;
    onApprove();
  };

  const handleStartReviewClick = () => {
    if (actionButtonsDisabled) return;
    onStartReview();
  };

  const handleRejectSubmit = () => {
    if (isSubmitting) return;
    if (trimmedNote.length > ADMIN_NOTE_MAX_LENGTH) return;
    onReject(trimmedNote.length > 0 ? trimmedNote : null);
  };

  const handleRequestDocumentsSubmit = () => {
    if (isSubmitting) return;
    if (trimmedNote.length === 0 || trimmedNote.length > ADMIN_NOTE_MAX_LENGTH) return;
    onRequestDocuments(trimmedNote);
  };

  const openDocument = async (document: ApplicationDocument) => {
    if (!supabase || openingDocumentId !== null) return;
    setDocumentOpenError(null);
    const popup = window.open("", "_blank");
    if (popup) {
      popup.opener = null;
    }
    setOpeningDocumentId(document.id);
    const { data, error } = await supabase.storage
      .from(BUSINESS_APPLICATION_DOCUMENTS_BUCKET)
      .createSignedUrl(document.storage_path, SIGNED_URL_EXPIRES_IN_SECONDS);
    setOpeningDocumentId(null);
    if (error || !data?.signedUrl) {
      popup?.close();
      setDocumentOpenError("Belge açılamadı. Lütfen tekrar deneyin.");
      return;
    }
    if (popup) {
      popup.location.href = data.signedUrl;
    } else {
      const link = window.document.createElement("a");
      link.href = data.signedUrl;
      link.target = "_blank";
      link.rel = "noopener noreferrer";
      window.document.body.appendChild(link);
      link.click();
      link.remove();
    }
  };

  return (
    <div className="detail-view">
      <div className="detail-header">
        <button
          type="button"
          className="back-button"
          onClick={onBack}
          disabled={isSubmitting}
        >
          ← Listeye Dön
        </button>
      </div>

      <div className="detail-title-row">
        <h2>{application.business_name}</h2>
        <span className={`status-badge ${badge.className}`}>{badge.label}</span>
      </div>
      <p className="hint-text">Başvuru Detayı</p>

      <dl className="detail-grid">
        <dt>Açıklama</dt>
        <dd>{application.description?.trim() || "—"}</dd>
        <dt>Telefon</dt>
        <dd>{application.phone?.trim() || "—"}</dd>
        <dt>E-posta</dt>
        <dd>{application.email?.trim() || "—"}</dd>
        <dt>Adres</dt>
        <dd>{application.address}</dd>
        <dt>İl</dt>
        <dd>{application.city}</dd>
        <dt>İlçe</dt>
        <dd>{application.district?.trim() || "—"}</dd>
        <dt>Başvuru Durumu</dt>
        <dd>
          <span className={`status-badge ${badge.className}`}>{badge.label}</span>
        </dd>
        <dt>Başvuru Tarihi</dt>
        <dd>{formatDateTime(application.created_at)}</dd>
        {application.admin_note?.trim() && (
          <>
            <dt>Yönetici Notu</dt>
            <dd className="admin-note">{application.admin_note}</dd>
          </>
        )}
      </dl>

      <section className="documents-section" aria-label="Başvuru belgeleri">
        <div className="documents-header">
          <h3>Başvuru Belgeleri</h3>
          <button
            type="button"
            className="secondary-button"
            onClick={() => void loadDocuments()}
            disabled={isLoadingDocuments}
          >
            Yenile
          </button>
        </div>
        <p className="hint-text documents-hint">
          Başvuruya yüklenmiş tüm belgeler burada listelenir. Belgeler gizli
          tutulur; her açılışta 60 saniye geçerli imzalı bağlantı üretilir.
        </p>

        {isLoadingDocuments && (
          <div className="state-box documents-state">
            <span className="spinner" aria-hidden="true" />
            <p>Belgeler yükleniyor...</p>
          </div>
        )}

        {!isLoadingDocuments && documentsError && (
          <div className="state-box documents-state">
            <p className="error-text" role="alert">
              {documentsError}
            </p>
            <button
              type="button"
              className="secondary-button"
              onClick={() => void loadDocuments()}
            >
              Tekrar Dene
            </button>
          </div>
        )}

        {!isLoadingDocuments && !documentsError && documents.length === 0 && (
          <p className="hint-text">Bu başvuruya henüz belge yüklenmemiş.</p>
        )}

        {!isLoadingDocuments && !documentsError && documents.length > 0 && (
          <ul className="document-list">
            {documents.map((document) => (
              <li key={document.id} className="document-item">
                <div className="document-info">
                  <span className="document-name">{document.file_name}</span>
                  <span className="document-meta">
                    {documentTypeLabel(document.mime_type)} ·{" "}
                    {formatFileSize(Number(document.file_size))} ·{" "}
                    {formatDateTime(document.created_at)}
                  </span>
                </div>
                <button
                  type="button"
                  className="secondary-button"
                  onClick={() => void openDocument(document)}
                  disabled={openingDocumentId !== null}
                >
                  {openingDocumentId === document.id ? "Açılıyor..." : "Belgeyi Aç"}
                </button>
              </li>
            ))}
          </ul>
        )}

        {documentOpenError && (
          <p className="error-text" role="alert">
            {documentOpenError}
          </p>
        )}
      </section>

      {infoMessage && (
        <p className="success-text" role="status">
          {infoMessage}
        </p>
      )}
      {errorMessage && (
        <p className="error-text" role="alert">
          {errorMessage}
        </p>
      )}

      {!hasAnyAction && (
        <p className="hint-text">
          Bu başvuru sonuçlandırılmıştır; onay veya reddetme işlemi yapılamaz.
        </p>
      )}

      {hasAnyAction && (
        <>
          {isAdditionalDocuments && (
            <p className="hint-text">
              Başvuru sahibinden ek belge bekleniyor. Belgeler yüklendiğinde
              başvuru yeniden incelemeye gönderilir; bu aşamada onay veya
              incelemeye alma işlemi yapılamaz.
            </p>
          )}
          <div className="detail-actions">
            {isPending && (
              <button
                type="button"
                className="secondary-button"
                onClick={handleStartReviewClick}
                disabled={actionButtonsDisabled}
              >
                İncelemeye Al
              </button>
            )}
            {canRequestDocuments && (
              <button
                type="button"
                className="secondary-button"
                onClick={() => openNoteForm("request_documents")}
                disabled={actionButtonsDisabled || noteFormMode === "request_documents"}
              >
                Ek Belge İste
              </button>
            )}
            {canReview && (
              <button
                type="button"
                className="primary-button"
                onClick={handleApproveClick}
                disabled={actionButtonsDisabled}
              >
                Onayla
              </button>
            )}
            {canReject && (
              <button
                type="button"
                className="danger-button"
                onClick={() => openNoteForm("reject")}
                disabled={actionButtonsDisabled || noteFormMode === "reject"}
              >
                Reddet
              </button>
            )}
          </div>

          {noteFormMode && (
            <div className="reject-form">
              <label className="field" htmlFor="admin-note">
                <span>
                  {noteFormMode === "reject"
                    ? "Yönetici Notu (isteğe bağlı)"
                    : "Ek Belge Açıklaması (zorunlu)"}
                </span>
                <textarea
                  id="admin-note"
                  rows={4}
                  maxLength={ADMIN_NOTE_MAX_LENGTH}
                  value={adminNote}
                  onChange={(event) => setAdminNote(event.target.value)}
                  placeholder={
                    noteFormMode === "reject"
                      ? "Reddetme gerekçesini yazabilirsiniz."
                      : "Başvuru sahibinden istenen ek belgeleri açıklayın."
                  }
                  disabled={isSubmitting}
                />
              </label>
              {noteFormMode === "request_documents" && (
                <p className="char-counter">
                  Bu açıklama başvuru sahibine gösterilir ve zorunludur.
                </p>
              )}
              <div className="reject-footer">
                <span className="char-counter">
                  {adminNote.length} / {ADMIN_NOTE_MAX_LENGTH}
                </span>
                <div className="reject-actions">
                  <button
                    type="button"
                    className="secondary-button"
                    onClick={closeNoteForm}
                    disabled={isSubmitting}
                  >
                    Vazgeç
                  </button>
                  {noteFormMode === "reject" ? (
                    <button
                      type="button"
                      className="danger-button"
                      onClick={handleRejectSubmit}
                      disabled={
                        isSubmitting || trimmedNote.length > ADMIN_NOTE_MAX_LENGTH
                      }
                      title={
                        trimmedNote.length > ADMIN_NOTE_MAX_LENGTH
                          ? ADMIN_NOTE_TOO_LONG_MESSAGE
                          : undefined
                      }
                    >
                      {isSubmitting ? "İşleniyor..." : "Reddetmeyi Onayla"}
                    </button>
                  ) : (
                    <button
                      type="button"
                      className="primary-button"
                      onClick={handleRequestDocumentsSubmit}
                      disabled={
                        isSubmitting ||
                        trimmedNote.length === 0 ||
                        trimmedNote.length > ADMIN_NOTE_MAX_LENGTH
                      }
                      title={
                        trimmedNote.length === 0
                          ? "Ek belge talebi için açıklama yazmalısınız."
                          : undefined
                      }
                    >
                      {isSubmitting ? "İşleniyor..." : "Talebi Gönder"}
                    </button>
                  )}
                </div>
              </div>
            </div>
          )}
        </>
      )}
    </div>
  );
}
