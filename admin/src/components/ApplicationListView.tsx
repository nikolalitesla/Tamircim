import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent
} from "react";
import { ApplicationDetailView } from "./ApplicationDetailView";
import {
  ADMIN_NOTE_MAX_LENGTH,
  ADMIN_NOTE_TOO_LONG_MESSAGE,
  DOCUMENTS_NOTE_REQUIRED_MESSAGE,
  toRpcErrorMessage
} from "../errors";
import { formatDate, statusBadge } from "../format";
import { supabase } from "../supabase";
import type { BusinessApplication } from "../types";

const STATUS_OPTIONS = [
  { value: "all", label: "Tümü" },
  { value: "pending", label: "İnceleme Bekliyor" },
  { value: "under_review", label: "İnceleniyor" },
  { value: "additional_documents_required", label: "Ek Belge Gerekli" },
  { value: "approved", label: "Onaylandı" },
  { value: "rejected", label: "Reddedildi" }
] as const;

type StatusFilter = (typeof STATUS_OPTIONS)[number]["value"];
type ApplicationAction =
  | "start_review"
  | "request_documents"
  | "approve"
  | "reject";

/**
 * Yönetici başvuru listesi ve detay ekranı.
 *
 * Liste `admin_list_business_applications` RPC'siyle, onay/reddetme işlemleri
 * `approve_business_application` / `reject_business_application` RPC'leriyle
 * yapılır. Yetki kontrolü sunucuda `is_admin()` ile zorlanır.
 */
export function ApplicationListView() {
  const [applications, setApplications] = useState<BusinessApplication[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [statusFilter, setStatusFilter] = useState<StatusFilter>("all");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [isActionInProgress, setIsActionInProgress] = useState(false);
  const isActionRunningRef = useRef(false);
  const [actionErrorMessage, setActionErrorMessage] = useState<string | null>(null);
  const [actionInfoMessage, setActionInfoMessage] = useState<string | null>(null);

  /**
   * Başvuruları yükler. `silent` modunda tam ekran yükleme göstergesi
   * gösterilmez ve hata durumunda mevcut liste korunur (işlem sonrası
   * yenilemelerde kullanılır).
   */
  const loadApplications = useCallback(
    async (options?: { silent?: boolean }): Promise<boolean> => {
      if (!supabase) return false;
      const silent = options?.silent === true;
      if (!silent) {
        setIsLoading(true);
        setErrorMessage(null);
      }

      const { data, error } = await supabase.rpc("admin_list_business_applications");

      if (!silent) setIsLoading(false);

      if (error) {
        if (!silent) {
          setApplications([]);
          setErrorMessage(
            toRpcErrorMessage(
              error,
              "Başvurular yüklenemedi. Lütfen tekrar deneyin."
            )
          );
        }
        return false;
      }

      setApplications((data ?? []) as BusinessApplication[]);
      return true;
    },
    []
  );

  useEffect(() => {
    void loadApplications();
  }, [loadApplications]);

  const filteredApplications = useMemo(() => {
    if (statusFilter === "all") return applications;
    return applications.filter((application) => application.status === statusFilter);
  }, [applications, statusFilter]);

  const selectedApplication = useMemo(
    () => applications.find((application) => application.id === selectedId) ?? null,
    [applications, selectedId]
  );

  const openDetail = (application: BusinessApplication) => {
    setSelectedId(application.id);
    setActionErrorMessage(null);
    setActionInfoMessage(null);
  };

  const backToList = () => {
    if (isActionInProgress) return;
    setSelectedId(null);
    setActionErrorMessage(null);
    setActionInfoMessage(null);
  };

  const handleRowKeyDown = (
    event: KeyboardEvent<HTMLTableRowElement>,
    application: BusinessApplication
  ) => {
    if (event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      openDetail(application);
    }
  };

  const runAction = async (
    action: ApplicationAction,
    application: BusinessApplication,
    adminNote: string | null
  ) => {
    if (!supabase || isActionRunningRef.current) return;

    const note = adminNote?.trim() || null;
    if (action === "request_documents" && !note) {
      setActionErrorMessage(DOCUMENTS_NOTE_REQUIRED_MESSAGE);
      return;
    }
    if (note && note.length > ADMIN_NOTE_MAX_LENGTH) {
      setActionErrorMessage(ADMIN_NOTE_TOO_LONG_MESSAGE);
      return;
    }

    isActionRunningRef.current = true;
    setIsActionInProgress(true);
    setActionErrorMessage(null);
    setActionInfoMessage(null);

    try {
      let result;
      switch (action) {
        case "start_review":
          result = await supabase.rpc("admin_start_business_application_review", {
            p_application_id: application.id
          });
          break;
        case "request_documents":
          result = await supabase.rpc("admin_request_business_application_documents", {
            p_application_id: application.id,
            p_note: note
          });
          break;
        case "approve":
          result = await supabase.rpc("approve_business_application", {
            p_application_id: application.id
          });
          break;
        case "reject":
          result = await supabase.rpc("reject_business_application", {
            p_application_id: application.id,
            p_admin_note: note
          });
          break;
      }

      if (result.error) {
        const fallbackByAction: Record<ApplicationAction, string> = {
          start_review: "Başvuru incelemeye alınamadı. Lütfen tekrar deneyin.",
          request_documents: "Ek belge talebi gönderilemedi. Lütfen tekrar deneyin.",
          approve: "Başvuru onaylanamadı. Lütfen tekrar deneyin.",
          reject: "Başvuru reddedilemedi. Lütfen tekrar deneyin."
        };
        setActionErrorMessage(
          toRpcErrorMessage(result.error, fallbackByAction[action])
        );
        // Başvuru durumu değişmiş, bulunamadıysa veya onaylı başvuru varsa güncel durumu al.
        if (
          result.error.code === "22000" ||
          result.error.code === "P0002" ||
          result.error.code === "P0003"
        ) {
          await loadApplications({ silent: true });
        }
        return;
      }

      // Sunucu yanıtı void olduğu için bilinen sonucu yerel olarak yansıt.
      let optimisticPatch: Partial<BusinessApplication>;
      let successMessage: string;
      switch (action) {
        case "start_review":
          optimisticPatch = { status: "under_review" };
          successMessage = "Başvuru incelemeye alındı.";
          break;
        case "request_documents":
          optimisticPatch = {
            status: "additional_documents_required",
            admin_note: note
          };
          successMessage = "Ek belge talebi başvuru sahibine iletildi.";
          break;
        case "approve":
          optimisticPatch = { status: "approved" };
          successMessage = "Başvuru onaylandı ve işletme yayına alındı.";
          break;
        case "reject":
          optimisticPatch = { status: "rejected", admin_note: note };
          successMessage = "Başvuru reddedildi.";
          break;
      }
      setApplications((previous) =>
        previous.map((item) =>
          item.id === application.id ? { ...item, ...optimisticPatch } : item
        )
      );
      setActionInfoMessage(successMessage);

      // Liste ve detayı sunucudaki güncel verilerle tazele.
      await loadApplications({ silent: true });
    } finally {
      isActionRunningRef.current = false;
      setIsActionInProgress(false);
    }
  };

  return (
    <section className="card">
      {selectedId ? (
        selectedApplication ? (
          <ApplicationDetailView
            application={selectedApplication}
            isSubmitting={isActionInProgress}
            errorMessage={actionErrorMessage}
            infoMessage={actionInfoMessage}
            onBack={backToList}
            onStartReview={() =>
              void runAction("start_review", selectedApplication, null)
            }
            onRequestDocuments={(note) =>
              void runAction("request_documents", selectedApplication, note)
            }
            onApprove={() => void runAction("approve", selectedApplication, null)}
            onReject={(adminNote) =>
              void runAction("reject", selectedApplication, adminNote)
            }
          />
        ) : (
          <div className="state-box">
            <p>Başvuru bulunamadı. Liste güncel olmayabilir.</p>
            <button type="button" className="secondary-button" onClick={backToList}>
              Listeye Dön
            </button>
          </div>
        )
      ) : (
        <>
          <div className="list-toolbar">
            <div>
              <h2>İşletme Başvuruları</h2>
              {!isLoading && !errorMessage && (
                <p className="hint-text">
                  {applications.length} başvuru
                  {statusFilter !== "all" && ` · ${filteredApplications.length} sonuç`}
                  {applications.length > 0 && " · Detay için bir satıra dokunun."}
                </p>
              )}
            </div>
            <label className="filter-field">
              <span>Durum</span>
              <select
                value={statusFilter}
                onChange={(event) => setStatusFilter(event.target.value as StatusFilter)}
                disabled={isLoading || errorMessage !== null}
              >
                {STATUS_OPTIONS.map((option) => (
                  <option key={option.value} value={option.value}>
                    {option.label}
                  </option>
                ))}
              </select>
            </label>
          </div>

          {isLoading && (
            <div className="state-box">
              <span className="spinner" aria-hidden="true" />
              <p>Başvurular yükleniyor...</p>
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
                onClick={() => void loadApplications()}
              >
                Tekrar Dene
              </button>
            </div>
          )}

          {!isLoading && !errorMessage && filteredApplications.length === 0 && (
            <div className="state-box">
              <p>
                {statusFilter === "all"
                  ? "Henüz işletme başvurusu bulunmuyor."
                  : "Seçilen durumda başvuru bulunmuyor."}
              </p>
            </div>
          )}

          {!isLoading && !errorMessage && filteredApplications.length > 0 && (
            <div className="table-wrapper">
              <table className="applications-table">
                <thead>
                  <tr>
                    <th>İşletme Adı</th>
                    <th>İl</th>
                    <th>İlçe</th>
                    <th>Durum</th>
                    <th>Başvuru Tarihi</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredApplications.map((application) => {
                    const badge = statusBadge(application.status);
                    return (
                      <tr
                        key={application.id}
                        className="clickable-row"
                        tabIndex={0}
                        onClick={() => openDetail(application)}
                        onKeyDown={(event) => handleRowKeyDown(event, application)}
                        aria-label={`${application.business_name} başvuru detayını aç`}
                      >
                        <td data-label="İşletme Adı" className="cell-strong">
                          {application.business_name}
                        </td>
                        <td data-label="İl">{application.city}</td>
                        <td data-label="İlçe">{application.district || "—"}</td>
                        <td data-label="Durum">
                          <span className={`status-badge ${badge.className}`}>
                            {badge.label}
                          </span>
                        </td>
                        <td data-label="Başvuru Tarihi">
                          {formatDate(application.created_at)}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </section>
  );
}
