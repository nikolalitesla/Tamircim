import { useState, type FormEvent } from "react";

interface LoginViewProps {
  isSubmitting: boolean;
  errorMessage: string | null;
  onSubmit: (email: string, password: string) => void;
}

/** E-posta/şifre ile yönetici giriş formu. */
export function LoginView({ isSubmitting, errorMessage, onSubmit }: LoginViewProps) {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (isSubmitting) return;
    onSubmit(email.trim(), password);
  };

  return (
    <section className="card login-card">
      <h2>Yönetici Girişi</h2>
      <p className="hint-text">
        Panele erişmek için yönetici yetkisi olan hesabınızla giriş yapın.
      </p>
      <form onSubmit={handleSubmit} className="form">
        <label className="field">
          <span>E-posta</span>
          <input
            type="email"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            autoComplete="username"
            required
            disabled={isSubmitting}
          />
        </label>
        <label className="field">
          <span>Şifre</span>
          <input
            type="password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            autoComplete="current-password"
            required
            disabled={isSubmitting}
          />
        </label>
        <button type="submit" className="primary-button" disabled={isSubmitting}>
          {isSubmitting ? "Giriş yapılıyor..." : "Giriş Yap"}
        </button>
      </form>
      {errorMessage && <p className="error-text" role="alert">{errorMessage}</p>}
    </section>
  );
}
