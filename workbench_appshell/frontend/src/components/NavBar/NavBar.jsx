import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { Bell, CircleHelp, Search } from "lucide-react";
import { formatDate, formatDateTime } from "../../utils/dateTime";
import { followNotifications } from "../../notifications/stream";
import "./NavBar.css";

const notificationPageSize = 30;

/**
 * Horizontal top bar - utility chrome (search, notifications, help, user
 * menu), matching the uploaded TODP design. Primary navigation lives in
 * the vertical SideBar; this bar is app-wide chrome that stays constant
 * across modules.
 */
export default function NavBar({ apiClient, modules, user, onLogout, onSessionExpired, orgName = "Workbench" }) {
  const [businessDate, setBusinessDate] = useState(null);
  const [search, setSearch] = useState("");
  const [searchOpen, setSearchOpen] = useState(false);
  const [userMenuOpen, setUserMenuOpen] = useState(false);
  const [notificationsOpen, setNotificationsOpen] = useState(false);
  const [notifications, setNotifications] = useState({ unreadCount: 0, items: [] });
  const [notificationItems, setNotificationItems] = useState([]);
  const [notificationHasMore, setNotificationHasMore] = useState(false);
  const [notificationListLoading, setNotificationListLoading] = useState(false);
  const [notificationMoreLoading, setNotificationMoreLoading] = useState(false);
  const [confirmClearNotifications, setConfirmClearNotifications] = useState(false);
  const [clearingNotifications, setClearingNotifications] = useState(false);
  const [notificationError, setNotificationError] = useState("");
  const [highlightedOnOpen, setHighlightedOnOpen] = useState(() => new Set());
  const notificationsRef = useRef(null);
  const notificationRequest = useRef(0);
  const notificationMenuRequest = useRef(0);
  const notificationListRequest = useRef(0);
  const navigate = useNavigate();
  const menuOpen = useRef(false);
  menuOpen.current = notificationsOpen;

  useEffect(() => {
    let pending;
    async function loadBusinessDate() {
      pending?.abort();
      const request = new AbortController();
      pending = request;
      try {
        const { data } = await apiClient.get("/business-date", { signal: request.signal });
        if (!request.signal.aborted) setBusinessDate(data?.businessDate ?? null);
      } catch {
        if (!request.signal.aborted) setBusinessDate(null);
      }
    }
    void loadBusinessDate();
    window.addEventListener("focus", loadBusinessDate);
    return () => {
      window.removeEventListener("focus", loadBusinessDate);
      pending?.abort();
    };
  }, [apiClient]);

  const closeNotifications = useCallback(() => {
    notificationMenuRequest.current += 1;
    setNotificationsOpen(false);
    setConfirmClearNotifications(false);
    setHighlightedOnOpen(new Set());
  }, []);

  const refreshNotifications = useCallback(async () => {
    const requestId = ++notificationRequest.current;
    try {
      const response = await apiClient.get("/notifications/summary");
      if (requestId !== notificationRequest.current) return;
      setNotifications(response.data);
      setNotificationError("");
    } catch {
      if (requestId === notificationRequest.current) setNotificationError("Notifications could not be loaded.");
    }
  }, [apiClient]);

  const openNotifications = async () => {
    const menuRequestId = ++notificationMenuRequest.current;
    const listRequestId = ++notificationListRequest.current;
    setNotificationsOpen(true);
    setNotificationItems([]);
    setNotificationHasMore(false);
    setHighlightedOnOpen(new Set());
    setNotificationError("");
    setNotificationListLoading(true);
    try {
      const response = await apiClient.get("/notifications", { params: { limit: notificationPageSize, offset: 0 } });
      if (menuRequestId !== notificationMenuRequest.current || listRequestId !== notificationListRequest.current) return;
      const items = response.data.items;
      setNotificationItems(items);
      setNotificationHasMore(items.length === notificationPageSize);
      setHighlightedOnOpen(new Set(items.filter(item => !item.readAt).map(item => item.id)));
      try {
        await apiClient.patch("/notifications/read-all");
        await refreshNotifications();
      } catch {
        if (menuRequestId === notificationMenuRequest.current) {
          setNotificationError("Could not mark notifications as viewed. Please try reopening the bell.");
        }
      }
    } catch {
      if (menuRequestId === notificationMenuRequest.current) {
        setNotificationError("Notifications could not be loaded.");
      }
    } finally {
      if (menuRequestId === notificationMenuRequest.current) setNotificationListLoading(false);
    }
  };

  const loadOlderNotifications = async () => {
    if (notificationMoreLoading || !notificationHasMore) return;
    const menuRequestId = notificationMenuRequest.current;
    const listRequestId = notificationListRequest.current;
    setNotificationMoreLoading(true);
    try {
      const response = await apiClient.get("/notifications", {
        params: { limit: notificationPageSize, offset: notificationItems.length },
      });
      if (menuRequestId !== notificationMenuRequest.current || listRequestId !== notificationListRequest.current) return;
      setNotificationItems(current => {
        const existing = new Set(current.map(item => item.id));
        return [...current, ...response.data.items.filter(item => !existing.has(item.id))];
      });
      setNotificationHasMore(response.data.items.length === notificationPageSize);
      setNotificationError("");
    } catch {
      if (menuRequestId === notificationMenuRequest.current) setNotificationError("Could not load older notifications.");
    } finally {
      setNotificationMoreLoading(false);
    }
  };

  const clearNotifications = async () => {
    if (!confirmClearNotifications || clearingNotifications) return;
    const menuRequestId = notificationMenuRequest.current;
    setClearingNotifications(true);
    try {
      await apiClient.delete("/notifications");
      if (menuRequestId !== notificationMenuRequest.current) return;
      notificationMenuRequest.current += 1; // Ignore any older page request still in flight.
      notificationListRequest.current += 1;
      setNotificationItems([]);
      setNotificationHasMore(false);
      setHighlightedOnOpen(new Set());
      setNotifications({ unreadCount: 0, items: [] });
      setConfirmClearNotifications(false);
      setNotificationError("");
      refreshNotifications();
    } catch {
      if (menuRequestId === notificationMenuRequest.current) {
        setNotificationError("Could not clear notifications. Please try again.");
      }
    } finally {
      setClearingNotifications(false);
    }
  };

  useEffect(() => {
    setNotifications({ unreadCount:0, items:[] }); setNotificationItems([]);
    setNotificationsOpen(false); setHighlightedOnOpen(new Set());
    refreshNotifications();
    const controller = new AbortController();
    void followNotifications(apiClient, {
      signal:controller.signal,
      onSummary:summary => {
        if (controller.signal.aborted) return;
        notificationRequest.current++; // Supersede any older REST summary response.
        setNotifications(summary); setNotificationError("");
        if (menuOpen.current) {
          const menuRequestId = notificationMenuRequest.current;
          const listRequestId = ++notificationListRequest.current;
          // Reconcile the whole first page, including bursts larger than the eight-item summary.
          // Older page requests are discarded without interfering with mark-read/clear operations.
          void apiClient.get("/notifications", { params:{ limit:notificationPageSize, offset:0 }, signal:controller.signal }).then(response => {
            if (controller.signal.aborted || !menuOpen.current || menuRequestId !== notificationMenuRequest.current || listRequestId !== notificationListRequest.current) return;
            setNotificationItems(response.data.items);
            setNotificationHasMore(response.data.items.length === notificationPageSize);
            setHighlightedOnOpen(current => new Set([...current,...response.data.items.filter(item => !item.readAt).map(item => item.id)]));
          }).catch(() => { if (!controller.signal.aborted) setNotificationError("Could not refresh the notification list."); });
        }
      },
      onError:() => { if (!controller.signal.aborted) setNotificationError("Live notifications are reconnecting…"); },
      onAuthExpired:() => { if (!controller.signal.aborted) { controller.abort(); onSessionExpired?.(); } },
    });
    const onFocus = () => refreshNotifications();
    window.addEventListener("focus", onFocus);
    return () => {
      controller.abort(); notificationRequest.current++; notificationMenuRequest.current++;
      window.removeEventListener("focus", onFocus);
    };
  }, [apiClient, refreshNotifications, user?.provider, user?.oid, onSessionExpired]);

  useEffect(() => {
    if (!notificationsOpen) return;
    const onPointerDown = event => {
      if (!notificationsRef.current?.contains(event.target)) closeNotifications();
    };
    const onEscape = event => {
      if (event.key === "Escape") closeNotifications();
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onEscape);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onEscape);
    };
  }, [notificationsOpen, closeNotifications]);

  const openNotification = item => {
    const allowed = modules.some(module => item.targetPath === module.path || item.targetPath.startsWith(`${module.path}/`));
    if (!allowed) {
      setNotificationError("This notification's module is not available to your account.");
      return;
    }
    closeNotifications();
    navigate(item.targetPath);
  };

  const results = useMemo(() => {
    if (!search.trim()) return [];
    const q = search.toLowerCase();
    return modules.filter((m) => m.label.toLowerCase().includes(q)).slice(0, 6);
  }, [search, modules]);

  const displayName = user?.name || "Signed out";
  const initials = (user?.name || "?")
    .split(" ")
    .map((p) => p[0])
    .slice(0, 2)
    .join("")
    .toUpperCase();


  return (
    <header className="wb-topbar">
      <div className="wb-topbar__brand">
        <span className="wb-topbar__title">{orgName}</span>
        <span className="wb-topbar__badge">WB</span>
      </div>

      <div className="wb-topbar__search">
        <Search className="wb-topbar__search-icon" size={16} strokeWidth={2} aria-hidden="true" />
        <input
          aria-label="Search modules"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          onFocus={() => setSearchOpen(true)}
          onBlur={() => setTimeout(() => setSearchOpen(false), 120)}
          placeholder="Search modules…"
        />
        {searchOpen && results.length > 0 && (
          <div className="wb-topbar__search-results">
            {results.map((r) => (
              <button
                key={r.key}
                onMouseDown={() => navigate(r.path)}
                className="wb-topbar__search-result"
              >
                <span className="wb-topbar__search-result-abbr">{r.abbr}</span>
                <span>{r.label}</span>
              </button>
            ))}
          </div>
        )}
      </div>

      <div className="wb-topbar__right">
        <div className="wb-topbar__date">
          <div className="wb-topbar__date-line1">Business date (GMT+8)</div>
          <div className="wb-topbar__date-line2">{formatDate(businessDate)}</div>
        </div>

        <div className="wb-topbar__notifications" ref={notificationsRef}>
          <button className="wb-topbar__icon-btn" title="Notifications"
            aria-label={`Notifications${notifications.unreadCount ? `, ${notifications.unreadCount} unread` : ""}`}
            aria-expanded={notificationsOpen} aria-controls="wb-notification-list"
            onClick={() => notificationsOpen ? closeNotifications() : openNotifications()}>
            <span className="wb-topbar__notification-live" role="status" aria-live="polite">{notifications.unreadCount} unread notifications</span>
            <Bell size={18} strokeWidth={1.8} aria-hidden="true" />
            {notifications.unreadCount > 0 && <span className="wb-topbar__notification-count">{notifications.unreadCount > 99 ? "99+" : notifications.unreadCount}</span>}
          </button>
          {notificationsOpen && <div className="wb-topbar__notification-menu" id="wb-notification-list">
            <div className="wb-topbar__notification-heading">
              <span>Notifications</span>
              {notificationItems.length > 0 && !confirmClearNotifications && <button type="button"
                className="wb-topbar__notification-clear-trigger" onClick={() => setConfirmClearNotifications(true)}>
                Clear all
              </button>}
            </div>
            {confirmClearNotifications && <div className="wb-topbar__notification-confirm" role="group" aria-label="Clear all notifications confirmation">
              <span>Remove all your notifications? This cannot be undone.</span>
              <div className="wb-topbar__notification-confirm-actions">
                <button type="button" disabled={clearingNotifications} onClick={() => setConfirmClearNotifications(false)}>Keep notifications</button>
                <button type="button" className="wb-topbar__notification-confirm-delete" disabled={clearingNotifications}
                  onClick={clearNotifications}>{clearingNotifications ? "Clearing…" : "Clear all"}</button>
              </div>
            </div>}
            {notificationError && <p className="wb-topbar__notification-error" role="alert">{notificationError}</p>}
            {notificationListLoading && <p className="wb-topbar__notification-empty">Loading notifications…</p>}
            {!notificationListLoading && !notificationItems.length && !notificationError && <p className="wb-topbar__notification-empty">No notifications yet.</p>}
            <div className="wb-topbar__notification-items">
              {notificationItems.map(item => <button type="button" key={item.id}
                className={`wb-topbar__notification-item${!item.readAt || highlightedOnOpen.has(item.id) ? " wb-topbar__notification-item--unread" : ""}`}
                onClick={() => openNotification(item)}>
                <span className="wb-topbar__notification-item-title">{item.title}</span>
                <span className="wb-topbar__notification-preview">{item.preview}</span>
                <time className="wb-topbar__notification-time" dateTime={item.createdAt}>{formatDateTime(item.createdAt)}</time>
              </button>)}
              {notificationHasMore && <button type="button" className="wb-topbar__notification-load-more"
                disabled={notificationMoreLoading} onClick={loadOlderNotifications}>
                {notificationMoreLoading ? "Loading…" : "Load older notifications"}
              </button>}
            </div>
          </div>}
        </div>

        <button className="wb-topbar__icon-btn wb-topbar__help" title="Help" aria-label="Help">
          <CircleHelp size={18} strokeWidth={1.8} aria-hidden="true" />
        </button>

        <div className="wb-topbar__user-wrap">
          <button
            className="wb-topbar__user"
            aria-label={`Account menu for ${displayName}`}
            title={displayName}
            aria-expanded={userMenuOpen}
            onClick={() => setUserMenuOpen((o) => !o)}
            onBlur={() => setTimeout(() => setUserMenuOpen(false), 120)}
          >
            <span className="wb-topbar__avatar" aria-hidden="true">{initials}</span>
            <span className="wb-topbar__user-name">{displayName}</span>
          </button>
          {userMenuOpen && (
            <div className="wb-topbar__user-menu">
              <button onClick={onLogout}>Sign out</button>
            </div>
          )}
        </div>
      </div>
    </header>
  );
}
