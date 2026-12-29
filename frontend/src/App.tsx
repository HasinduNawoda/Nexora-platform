import { useEffect, useState } from "react";
import { BrowserRouter, Routes, Route, Navigate } from "react-router-dom";
import ScrollToTop from "./components/ScrollToTop";
import NewsFeed from "./pages/admin/NewsFeed";
import NewsletterStudio from "./pages/admin/NewsletterStudio";
import GmailCallback from "./pages/admin/GmailCallback";
import RegisteredUsers from "./pages/admin/RegisteredUsers";
import UnsubscribePage from "./pages/UnsubscribePage";
import Homepage from "./pages/Homepage";
import ArticlePage from "./pages/ArticlePage";
import About from "./pages/About";
import ReaderAuthPage from "./components/auth/ReaderAuthPage";
import UserPreferencesPage from "./pages/UserPreferencesPage";
import ForYouPage from "./pages/ForYouPage";
import ReadingHistoryPage from "./pages/ReadingHistoryPage";
import SettingsPage from "./pages/SettingsPage";
import PrivacyPolicy from "./pages/legal/PrivacyPolicy";
import TermsOfService from "./pages/legal/TermsOfService";
import AdminLogin from "./pages/admin/AdminLogin";
import AdminDashboard from "./pages/admin/AdminDashboard";
import ArticleList from "./pages/admin/ArticleList";
import ArticleEditor from "./pages/admin/ArticleEditor";
import CategoryManager from "./pages/admin/CategoryManager";
import { api, setSessionHint } from "./lib/api";
import { EmaProvider } from "./lib/emaContext";
import { NewsletterProvider } from "./lib/newsletterContext";
import EmaChatWidget from "./components/chat/EmaChatWidget";
import CookieBanner from "./components/CookieBanner";
import FollowModal from "./components/FollowModal";

function ProtectedRoute({ children }: { children: React.ReactNode }) {
  const [status, setStatus] = useState<"checking" | "valid" | "invalid">("checking");

  useEffect(() => {
    let cancelled = false;
    api
      .get<{ username: string; role?: string }>("/auth/me")
      .then((res) => {
        if (!cancelled) {
          if (res.role !== "ADMIN") {
            setStatus("invalid");
            return;
          }
          setSessionHint(true);
          setStatus("valid");
        }
      })
      .catch(() => {
        if (!cancelled) {
          setSessionHint(false);
          setStatus("invalid");
        }
      });

    return () => {
      cancelled = true;
    };
  }, []);

  if (status === "invalid") {
    return <Navigate to="/admin/login" replace />;
  }
  if (status === "checking") {
    return (
      <div className="flex min-h-screen items-center justify-center bg-zinc-50 font-mono text-xs text-zinc-400">
        Verifying session…
      </div>
    );
  }
  return <>{children}</>;
}

function UserProtectedRoute({ children }: { children: React.ReactNode }) {
  const [status, setStatus] = useState<"checking" | "valid" | "invalid">("checking");

  useEffect(() => {
    let cancelled = false;
    api
      .get<{ username: string; role?: string }>("/auth/me")
      .then((res) => {
        if (!cancelled) {
          if (res.role === "USER") {
            setSessionHint(true);
            setStatus("valid");
          } else {
            setStatus("invalid");
          }
        }
      })
      .catch(() => {
        if (!cancelled) {
          setSessionHint(false);
          setStatus("invalid");
        }
      });

    return () => {
      cancelled = true;
    };
  }, []);

  if (status === "invalid") {
    return <Navigate to="/login" replace />;
  }
  if (status === "checking") {
    return (
      <div className="flex min-h-screen items-center justify-center bg-[#F7F8FA] font-mono text-xs text-slate-400">
        Verifying session…
      </div>
    );
  }
  return <>{children}</>;
}

export default function App() {
  return (
    <BrowserRouter>
      <NewsletterProvider>
      <EmaProvider>
      <ScrollToTop />
      <Routes>
        {/* Public */}
        <Route path="/" element={<Homepage />} />
        <Route path="/articles/:slug" element={<ArticlePage />} />
        <Route path="/about" element={<About />} />
        <Route path="/privacy" element={<PrivacyPolicy />} />
        <Route path="/terms" element={<TermsOfService />} />
        <Route path="/unsubscribe" element={<UnsubscribePage />} />

        {/* Reader auth & personalized pages */}
        <Route path="/login" element={<ReaderAuthPage />} />
        <Route path="/register" element={<ReaderAuthPage />} />
        <Route path="/for-you" element={<UserProtectedRoute><ForYouPage /></UserProtectedRoute>} />
        <Route path="/preferences" element={<UserProtectedRoute><UserPreferencesPage /></UserProtectedRoute>} />
        <Route path="/history" element={<UserProtectedRoute><ReadingHistoryPage /></UserProtectedRoute>} />
        <Route path="/settings" element={<UserProtectedRoute><SettingsPage /></UserProtectedRoute>} />

        {/* Admin auth */}
        <Route path="/admin/login" element={<AdminLogin />} />

        {/* Gmail OAuth callback — requires authenticated admin session */}
        <Route path="/admin/gmail/callback" element={<ProtectedRoute><GmailCallback /></ProtectedRoute>} />

        {/* Protected admin routes */}
        <Route path="/admin" element={<ProtectedRoute><AdminDashboard /></ProtectedRoute>} />
        <Route path="/admin/articles" element={<ProtectedRoute><ArticleList /></ProtectedRoute>} />
        <Route path="/admin/articles/new" element={<ProtectedRoute><ArticleEditor /></ProtectedRoute>} />
        <Route path="/admin/articles/:id/edit" element={<ProtectedRoute><ArticleEditor /></ProtectedRoute>} />
        <Route path="/admin/categories" element={<ProtectedRoute><CategoryManager /></ProtectedRoute>} />
        <Route path="/admin/news-feed" element={<ProtectedRoute><NewsFeed /></ProtectedRoute>} />
        <Route path="/admin/newsletter" element={<ProtectedRoute><NewsletterStudio /></ProtectedRoute>} />
        <Route path="/admin/users" element={<ProtectedRoute><RegisteredUsers /></ProtectedRoute>} />
      </Routes>
      <EmaChatWidget />
      <CookieBanner />
      <FollowModal />
      </EmaProvider>
      </NewsletterProvider>
    </BrowserRouter>
  );
}
