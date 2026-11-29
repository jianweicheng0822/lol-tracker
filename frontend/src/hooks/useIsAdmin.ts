/**
 * @file useIsAdmin.ts
 * @description Whether the logged-in user is a site admin, as the server says.
 * @module frontend.hooks
 */
import { useEffect, useState } from "react";
import { fetchAdminStatus } from "../api";
import { useAuth } from "./useAuth";

/** True when the server says the current user is an admin; false while logged out or unknown. */
export function useIsAdmin(): boolean {
  const { isLoggedIn, username } = useAuth();
  // Which username the server said is an admin; compared to the current one so a stale answer never shows
  const [adminFor, setAdminFor] = useState<string | null>(null);

  useEffect(() => {
    if (!isLoggedIn || !username) return;
    let active = true;
    fetchAdminStatus().then((admin) => { if (active) setAdminFor(admin ? username : null); });
    return () => { active = false; };
  }, [isLoggedIn, username]);

  return isLoggedIn && username !== null && adminFor === username;
}
