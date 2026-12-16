import { useState, useEffect, useCallback } from "react";

const API_URL = "http://localhost:8080/api/news";

const colors = {
  bg: "#ffffff",
  text: "#0f172a",
  textMuted: "#64748b",
  textFaint: "#94a3b8",
  blue: "#2563eb",
  blueHover: "#3b82f6",
  blueLight: "#eff6ff",
  blueBorder: "#bfdbfe",
  red: "#dc2626",
  redBg: "#fef2f2",
  redBorder: "#fecaca",
};

const styles = {
  page: {
    minHeight: "100vh",
    background: colors.bg,
    color: colors.text,
    fontFamily:
      "-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif",
    textAlign: "left",
  },
  container: {
    maxWidth: 640,
    margin: "0 auto",
    padding: "40px 24px",
  },
  header: {
    display: "flex",
    alignItems: "flex-start",
    justifyContent: "space-between",
    borderBottom: `1px solid ${colors.blueBorder}`,
    paddingBottom: 16,
    marginBottom: 32,
  },
  title: {
    fontSize: 22,
    fontWeight: 700,
    color: colors.blue,
    margin: 0,
  },
  subtitle: {
    fontSize: 14,
    color: colors.textMuted,
    margin: "4px 0 0",
  },
  manageBtn: {
    whiteSpace: "nowrap",
    borderRadius: 6,
    border: `1px solid ${colors.blueBorder}`,
    background: colors.blueLight,
    color: colors.blue,
    fontSize: 13,
    fontWeight: 500,
    padding: "6px 12px",
    cursor: "pointer",
  },
  sectionHead: {
    display: "flex",
    alignItems: "center",
    justifyContent: "space-between",
    marginBottom: 16,
  },
  sectionLabel: {
    fontSize: 13,
    fontWeight: 600,
    textTransform: "uppercase",
    letterSpacing: 0.5,
    color: colors.textMuted,
    margin: 0,
  },
  fetchBtn: {
    borderRadius: 6,
    border: "none",
    background: colors.blue,
    color: "#fff",
    fontSize: 13,
    fontWeight: 500,
    padding: "8px 14px",
    cursor: "pointer",
  },
  timestamp: {
    fontFamily: "monospace",
    fontSize: 12,
    color: colors.textFaint,
    marginRight: 12,
  },
  errorBox: {
    borderRadius: 6,
    border: `1px solid ${colors.redBorder}`,
    background: colors.redBg,
    color: colors.red,
    fontSize: 14,
    padding: "12px 16px",
    marginBottom: 16,
  },
  emptyBox: {
    borderRadius: 6,
    border: `1px dashed ${colors.blueBorder}`,
    color: colors.textFaint,
    fontSize: 14,
    textAlign: "center",
    padding: "24px 16px",
  },
  emailList: {
    listStyle: "none",
    margin: 0,
    padding: 0,
    display: "flex",
    flexDirection: "column",
    gap: 8,
  },
  emailItem: {
    borderRadius: 6,
    border: `1px solid ${colors.blueBorder}`,
    background: "#f8fafc",
    fontSize: 14,
    lineHeight: 1.6,
    color: "#334155",
    padding: "12px 16px",
  },
  overlay: {
    position: "fixed",
    inset: 0,
    background: "rgba(15, 23, 42, 0.5)",
    display: "flex",
    alignItems: "center",
    justifyContent: "center",
    padding: 24,
    zIndex: 10,
  },
  modal: {
    maxHeight: "85vh",
    width: "100%",
    maxWidth: 420,
    overflowY: "auto",
    borderRadius: 10,
    border: `1px solid ${colors.blueBorder}`,
    background: "#fff",
    padding: 20,
    boxShadow: "0 10px 30px rgba(0,0,0,0.15)",
  },
  modalHead: {
    display: "flex",
    alignItems: "center",
    justifyContent: "space-between",
    marginBottom: 16,
  },
  closeBtn: {
    background: "none",
    border: "none",
    fontSize: 16,
    color: colors.textFaint,
    cursor: "pointer",
  },
  label: {
    display: "block",
    fontSize: 12,
    fontWeight: 500,
    color: colors.textMuted,
    marginBottom: 12,
  },
  input: {
    marginTop: 4,
    width: "100%",
    boxSizing: "border-box",
    borderRadius: 6,
    border: `1px solid ${colors.blueBorder}`,
    background: "#fff",
    color: colors.text,
    fontSize: 14,
    padding: "8px 10px",
    outline: "none",
  },
  addBtn: {
    width: "100%",
    borderRadius: 6,
    border: "none",
    background: colors.blue,
    color: "#fff",
    fontSize: 14,
    fontWeight: 500,
    padding: "10px",
    cursor: "pointer",
    marginTop: 4,
  },
  senderList: {
    listStyle: "none",
    margin: "16px 0 0",
    padding: 0,
    borderRadius: 6,
    border: `1px solid ${colors.blueBorder}`,
    overflow: "hidden",
  },
  senderItem: {
    display: "flex",
    alignItems: "center",
    justifyContent: "space-between",
    padding: "10px 16px",
    borderBottom: `1px solid ${colors.blueBorder}`,
  },
  senderLabel: {
    fontSize: 12,
    fontWeight: 500,
    color: colors.blue,
    marginRight: 6,
  },
  removeBtn: {
    background: "none",
    border: "none",
    fontSize: 12,
    fontWeight: 500,
    color: colors.textFaint,
    cursor: "pointer",
  },
};

export default function App() {
  const [senders, setSenders] = useState([
    { id: crypto.randomUUID(), name: "OpenAI", handle: "@openai.com" },
    { id: crypto.randomUUID(), name: "TechCrunch", handle: "@techcrunch.com" },
  ]);
  const [nameInput, setNameInput] = useState("");
  const [handleInput, setHandleInput] = useState("");
  const [formError, setFormError] = useState("");
  const [showSenders, setShowSenders] = useState(false);

  const [emails, setEmails] = useState([]);
  const [loading, setLoading] = useState(false);
  const [fetchError, setFetchError] = useState("");
  const [lastFetched, setLastFetched] = useState(null);

  const addSender = (e) => {
    e.preventDefault();
    const name = nameInput.trim();
    const handle = handleInput.trim();

    if (!name || !handle) {
      setFormError("Enter both a name and an email or domain.");
      return;
    }
    if (!handle.includes("@")) {
      setFormError("Email or domain should include an @, e.g. @openai.com");
      return;
    }
    setSenders((prev) => [...prev, { id: crypto.randomUUID(), name, handle }]);
    setNameInput("");
    setHandleInput("");
    setFormError("");
  };

  const removeSender = (id) => {
    setSenders((prev) => prev.filter((s) => s.id !== id));
  };

  const fetchNews = useCallback(async () => {
    setLoading(true);
    setFetchError("");
    try {
      // Senders ලගේ handle (@domain.com) ටික කොමා වලින් වෙන් කරලා ගන්නවා
      const handles = senders.map(s => s.handle).join(',');
      
      // ඒ ලිස්ට් එක URL parameter එකක් විදියට Backend එකට යවනවා
      const res = await fetch(`${API_URL}?senders=${encodeURIComponent(handles)}`);
      
      if (!res.ok) throw new Error(`Server responded ${res.status}`);
      const data = await res.json();
      setEmails(Array.isArray(data) ? data : []);
      setLastFetched(new Date());
    } catch (err) {
      setFetchError(err.message || "Could not reach the backend.");
    } finally {
      setLoading(false);
    }
  }, [senders]); // senders array එක වෙනස් වෙනකොට මේක update වෙන්න ඕනේ

  useEffect(() => {
    fetchNews();
  }, [fetchNews]);

  return (
    <div style={styles.page}>
      <div style={styles.container}>
        <header style={styles.header}>
          <div>
            <h1 style={styles.title}>Signal</h1>
            <p style={styles.subtitle}>Filtered news, pulled straight from Gmail</p>
          </div>
          <button style={styles.manageBtn} onClick={() => setShowSenders(true)}>
            Manage senders ({senders.length})
          </button>
        </header>

        <section>
          <div style={styles.sectionHead}>
            <h2 style={styles.sectionLabel}>News feed</h2>
            <div style={{ display: "flex", alignItems: "center" }}>
              {lastFetched && (
                <span style={styles.timestamp}>
                  updated {lastFetched.toLocaleTimeString()}
                </span>
              )}
              <button style={styles.fetchBtn} onClick={fetchNews} disabled={loading}>
                {loading ? "Fetching…" : "Fetch news"}
              </button>
            </div>
          </div>

          {fetchError && <p style={styles.errorBox}>{fetchError}</p>}

          {loading && emails.length === 0 && !fetchError ? (
            <p style={styles.emptyBox}>Loading emails…</p>
          ) : emails.length === 0 && !fetchError ? (
            <p style={styles.emptyBox}>No emails found for the current filter.</p>
          ) : (
            <ul style={styles.emailList}>
              {emails.map((snippet, i) => (
                <li key={i} style={styles.emailItem}>
                  {snippet}
                </li>
              ))}
            </ul>
          )}
        </section>
      </div>

      {showSenders && (
        <div style={styles.overlay} onClick={() => setShowSenders(false)}>
          <div style={styles.modal} onClick={(e) => e.stopPropagation()}>
            <div style={styles.modalHead}>
              <h2 style={styles.sectionLabel}>Manage senders</h2>
              <button
                style={styles.closeBtn}
                onClick={() => setShowSenders(false)}
                aria-label="Close"
              >
                ✕
              </button>
            </div>

            <form onSubmit={addSender}>
              <label style={styles.label}>
                Name
                <input
                  type="text"
                  value={nameInput}
                  onChange={(e) => setNameInput(e.target.value)}
                  placeholder="OpenAI"
                  style={styles.input}
                />
              </label>
              <label style={styles.label}>
                Address
                <input
                  type="text"
                  value={handleInput}
                  onChange={(e) => setHandleInput(e.target.value)}
                  placeholder="@openai.com"
                  style={styles.input}
                />
              </label>
              {formError && (
                <p style={{ color: colors.red, fontSize: 13, margin: "0 0 8px" }}>
                  {formError}
                </p>
              )}
              <button type="submit" style={styles.addBtn}>
                Add sender
              </button>
            </form>

            {senders.length === 0 ? (
              <p style={{ ...styles.emptyBox, marginTop: 16 }}>
                No senders yet. Add one above.
              </p>
            ) : (
              <ul style={styles.senderList}>
                {senders.map((s, idx) => (
                  <li
                    key={s.id}
                    style={{
                      ...styles.senderItem,
                      borderBottom:
                        idx === senders.length - 1
                          ? "none"
                          : styles.senderItem.borderBottom,
                    }}
                  >
                    <div>
                      <p style={{ fontSize: 14, margin: 0 }}>
                        <span style={styles.senderLabel}>Name:</span>
                        {s.name}
                      </p>
                      <p style={{ fontFamily: "monospace", fontSize: 12, color: colors.textMuted, margin: "2px 0 0" }}>
                        <span style={{ ...styles.senderLabel, fontFamily: "inherit" }}>Address:</span>
                        {s.handle}
                      </p>
                    </div>
                    <button style={styles.removeBtn} onClick={() => removeSender(s.id)}>
                      Remove
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
