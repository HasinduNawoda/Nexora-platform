import { useEffect, useState } from "react";
import { BrowserRouter, Routes, Route, Navigate } from "react-router-dom";
import ScrollToTop from "./components/ScrollToTop";
import NewsFeed from "./pages/admin/NewsFeed";
import GmailCallback from "./pages/admin/GmailCallback";
import Homepage from "./pages/Homepage";
import ArticlePage from "./pages/ArticlePage";
import About from "./pages/About";
import UserLogin from "./pages/UserLogin";
import UserRegister from "./pages/UserRegister";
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
import { api, getAuthToken, setAuthToken } from "./lib/api";
import { EmaProvider } from "./lib/emaContext";
import EmaChatWidget from "./components/chat/EmaChatWidget";

let verifiedToken: string | null = null;

function ProtectedRoute({ children }: { children: React.ReactNode }) {
  const token = getAuthToken();
  const [status, setStatus] = useState<"checking" | "valid" | "invalid">(() => {
    if (!token) return "invalid";
    return verifiedToken === token ? "valid" : "checking";
  });

  useEffect(() => {
    if (!token) {
      verifiedToken = null;
      setStatus("invalid");
      return;
    }
    if (verifiedToken === token) {
      setStatus("valid");
      return;
    }

    let cancelled = false;
    api
      .get<{ username: string; role?: string }>("/auth/me")
      .then((res) => {
        if (!cancelled) {
          if (res.role && res.role !== "ADMIN") {
            verifiedToken = null;
            setStatus("invalid");
            return;
          }
          verifiedToken = token;
          setStatus("valid");
        }
      })
      .catch(() => {
        if (!cancelled) {
          verifiedToken = null;
          setAuthToken(null);
          setStatus("invalid");
        }
      });

    return () => {
      cancelled = true;
    };
  }, [token]);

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
  const token = getAuthToken();
  const [status, setStatus] = useState<"checking" | "valid" | "invalid">(() => {
    if (!token) return "invalid";
    return "checking";
  });

  useEffect(() => {
    if (!token) {
      setStatus("invalid");
      return;
    }

    let cancelled = false;
    api
      .get<{ username: string; role?: string }>("/auth/me")
      .then((res) => {
        if (!cancelled) {
          setStatus(res.role === "USER" ? "valid" : "invalid");
        }
      })
      .catch(() => {
        if (!cancelled) {
          setAuthToken(null);
          setStatus("invalid");
        }
      });

    return () => {
      cancelled = true;
    };
  }, [token]);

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
      <EmaProvider>
      <ScrollToTop />
      <Routes>
        {/* Public */}
        <Route path="/" element={<Homepage />} />
        <Route path="/articles/:slug" element={<ArticlePage />} />
        <Route path="/about" element={<About />} />
        <Route path="/privacy" element={<PrivacyPolicy />} />
        <Route path="/terms" element={<TermsOfService />} />

        {/* Reader auth & personalized pages */}
        <Route path="/login" element={<UserLogin />} />
        <Route path="/register" element={<UserRegister />} />
        <Route path="/for-you" element={<UserProtectedRoute><ForYouPage /></UserProtectedRoute>} />
        <Route path="/preferences" element={<UserProtectedRoute><UserPreferencesPage /></UserProtectedRoute>} />
        <Route path="/history" element={<UserProtectedRoute><ReadingHistoryPage /></UserProtectedRoute>} />
        <Route path="/settings" element={<UserProtectedRoute><SettingsPage /></UserProtectedRoute>} />

        {/* Admin auth */}
        <Route path="/admin/login" element={<AdminLogin />} />

        {/* Gmail OAuth callback — public, Google redirects browser here with ?code=&state= */}
        <Route path="/admin/gmail/callback" element={<GmailCallback />} />

        {/* Protected admin routes */}
        <Route path="/admin" element={<ProtectedRoute><AdminDashboard /></ProtectedRoute>} />
        <Route path="/admin/articles" element={<ProtectedRoute><ArticleList /></ProtectedRoute>} />
        <Route path="/admin/articles/new" element={<ProtectedRoute><ArticleEditor /></ProtectedRoute>} />
        <Route path="/admin/articles/:id/edit" element={<ProtectedRoute><ArticleEditor /></ProtectedRoute>} />
        <Route path="/admin/categories" element={<ProtectedRoute><CategoryManager /></ProtectedRoute>} />
        <Route path="/admin/news-feed" element={<ProtectedRoute><NewsFeed /></ProtectedRoute>} />
      </Routes>
      <EmaChatWidget />
      </EmaProvider>
    </BrowserRouter>
  );
}
