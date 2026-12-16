import { useCallback, useEffect, useState } from "react";
import type { AuthError } from "@supabase/supabase-js";
import { ApplicationListView } from "./components/ApplicationListView";
import { LoginView } from "./components/LoginView";
import { ReviewModerationView } from "./components/ReviewModerationView";
import { isSupabaseConfigured, supabase } from "./supabase";

type Status = "notConfigured" | "bootstrapping" | "signedOut" | "checking" | "admin";
type AdminSection = "applications" | "reviews";

/**
 * Yönetici panelinin kök bileşeni.
 *
 * Oturum kalıcılığı supabase-js tarafından yönetilir; sayfa yenilendiğinde
 * mevcut oturum okunur ve `is_admin` RPC'si ile yetki doğrulanır.
 */
export default function App() {
  const [status, setStatus] = useState<Status>(
    isSupabaseConfigured ? "bootstrapping" : "notConfigured"
  );
  const [userEmail, setUserEmail] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [isSigningIn, setIsSigningIn] = useState(false);
  const [section, setSection] = useState<AdminSection>("applications");

  const verifyAdmin = useCallback(async () => {
    if (!supabase) return;
    setStatus("checking");
    setErrorMessage(null);
    const { data, error } = await supabase.rpc("is_admin");
    if (error) {
      await supabase.auth.signOut();
      setStatus("signedOut");
      setErrorMessage("Yetki kontrolü yapılamadı. Lütfen tekrar giriş yapın.");
      return;
    }
    if (data === true) {
      setStatus("admin");
      return;
    }
    await supabase.auth.signOut();
    setStatus("signedOut");
    setErrorMessage("Bu panele erişim yetkiniz yok. Yönetici hesabıyla giriş yapın.");
  }, []);

  useEffect(() => {
    if (!supabase) return;
    let isActive = true;

    void supabase.auth.getSession().then(({ data }) => {
      if (!isActive) return;
      if (data.session) {
        setUserEmail(data.session.user.email ?? null);
        void verifyAdmin();
      } else {
        setStatus("signedOut");
      }
    });

    const { data: authListener } = supabase.auth.onAuthStateChange((_event, session) => {
      if (!isActive) return;
      if (session) {
        setUserEmail(session.user.email ?? null);
        return;
      }
      setUserEmail(null);
      setStatus((current) => (current === "notConfigured" ? current : "signedOut"));
    });

    return () => {
      isActive = false;
      authListener.subscription.unsubscribe();
    };
  }, [verifyAdmin]);

  const handleSignIn = async (email: string, password: string) => {
    if (!supabase) return;
    setIsSigningIn(true);
    setErrorMessage(null);
    const { error } = await supabase.auth.signInWithPassword({ email, password });
    setIsSigningIn(false);
    if (error) {
      setErrorMessage(toSignInMessage(error));
      return;
    }
    await verifyAdmin();
  };

  const handleSignOut = async () => {
    if (!supabase) return;
    await supabase.auth.signOut();
    setUserEmail(null);
    setErrorMessage(null);
    setSection("applications");
    setStatus("signedOut");
  };

  return (
    <div className="app-shell">
      <header className="app-header">
        <div>
          <h1>Tamircim Yönetici Paneli</h1>
          <p className="app-subtitle">
            İşletme başvuruları ve değerlendirme moderasyonu
          </p>
        </div>
        {status === "admin" && (
          <div className="session-box">
            {userEmail && <span className="session-email">{userEmail}</span>}
            <button type="button" className="secondary-button" onClick={handleSignOut}>
              Çıkış Yap
            </button>
          </div>
        )}
      </header>

      {status === "admin" && (
        <nav className="admin-nav" aria-label="Yönetici bölümleri">
          <button
            type="button"
            className={`admin-nav-button${section === "applications" ? " active" : ""}`}
            onClick={() => setSection("applications")}
            aria-current={section === "applications" ? "page" : undefined}
          >
            İşletme Başvuruları
          </button>
          <button
            type="button"
            className={`admin-nav-button${section === "reviews" ? " active" : ""}`}
            onClick={() => setSection("reviews")}
            aria-current={section === "reviews" ? "page" : undefined}
          >
            Değerlendirmeler
          </button>
        </nav>
      )}

      <main className="app-main">
        {status === "notConfigured" && <ConfigurationError />}

        {(status === "bootstrapping" || status === "checking") && (
          <div className="state-box">
            <span className="spinner" aria-hidden="true" />
            <p>{status === "checking" ? "Yetki kontrol ediliyor..." : "Oturum kontrol ediliyor..."}</p>
          </div>
        )}

        {status === "signedOut" && (
          <LoginView
            errorMessage={errorMessage}
            isSubmitting={isSigningIn}
            onSubmit={handleSignIn}
          />
        )}

        {status === "admin" &&
          (section === "applications" ? <ApplicationListView /> : <ReviewModerationView />)}
      </main>
    </div>
  );
}

function ConfigurationError() {
  return (
    <section className="card">
      <h2>Yapılandırma eksik</h2>
      <p>
        Supabase bağlantı bilgileri tanımlı değil. <code>admin/.env.local</code> dosyasına
        şu değişkenleri ekleyin:
      </p>
      <ul className="config-list">
        <li>
          <code>VITE_SUPABASE_URL</code>
        </li>
        <li>
          <code>VITE_SUPABASE_ANON_KEY</code>
        </li>
      </ul>
      <p className="hint-text">
        Yalnızca herkese açık anon/publishable anahtar kullanılmalıdır. Değişiklikten sonra
        geliştirme sunucusunu yeniden başlatın.
      </p>
    </section>
  );
}

function toSignInMessage(error: AuthError): string {
  switch (error.code) {
    case "invalid_credentials":
      return "E-posta veya şifre hatalı.";
    case "email_not_confirmed":
      return "E-posta adresiniz henüz doğrulanmamış.";
    case "over_request_rate_limit":
    case "over_email_send_rate_limit":
      return "Çok fazla deneme yapıldı. Lütfen biraz sonra tekrar deneyin.";
    default:
      return "Giriş yapılamadı. Lütfen tekrar deneyin.";
  }
}
