/**
 * @file SiteFooter.tsx
 * @description Footer on every page: links to the Terms of Service and Privacy Policy, and the
 * "not endorsed by Riot Games" notice that Riot's developer policies require.
 * @module frontend.components
 */
import { Link } from "react-router-dom";
import { COLORS } from "../utils/colors";

/** Riot's required legal notice for apps built on its API (wording from Riot's developer policies). */
export const RIOT_DISCLAIMER =
  "LoL Tracker isn't endorsed by Riot Games and doesn't reflect the views or opinions of Riot Games " +
  "or anyone officially involved in producing or managing Riot Games properties. Riot Games, and all " +
  "associated properties are trademarks or registered trademarks of Riot Games, Inc.";

export default function SiteFooter() {
  return (
    <footer style={styles.footer}>
      <nav style={styles.links} aria-label="Legal">
        <Link to="/terms" style={styles.link}>Terms of Service</Link>
        <span style={styles.dot} aria-hidden="true">·</span>
        <Link to="/privacy" style={styles.link}>Privacy Policy</Link>
      </nav>
      <p style={styles.disclaimer}>{RIOT_DISCLAIMER}</p>
    </footer>
  );
}

const styles: Record<string, React.CSSProperties> = {
  footer: {
    marginTop: 48,
    padding: "20px 20px 28px",
    borderTop: `1px solid ${COLORS.divider}`,
    textAlign: "center",
  },
  links: { display: "flex", justifyContent: "center", gap: 10, marginBottom: 10, fontSize: 13 },
  link: { color: COLORS.textSecondary, textDecoration: "none" },
  dot: { color: COLORS.textDim },
  disclaimer: {
    maxWidth: 720,
    margin: "0 auto",
    fontSize: 12,
    lineHeight: 1.5,
    color: COLORS.textDim,
  },
};
