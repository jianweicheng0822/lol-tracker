import { lazy, Suspense, useState } from "react";
import type { PlayerStats, MatchSummary, RankedEntry, TabId } from "../../types";
import { useIsMobile, STACK_BREAKPOINT } from "../../hooks/useIsMobile";
import OverviewSidebar from "../sidebar/OverviewSidebar";
import MatchList from "../MatchList";
import LpSparkline from "../sidebar/LpSparkline";
import UpgradeModal from "../UpgradeModal";
import { COLORS } from "../../utils/colors";
import { useIsAdmin } from "../../hooks/useIsAdmin";

// Lazy-loaded so Recharts (~340 kB) is only downloaded when the modal is opened
const PerformanceModal = lazy(() => import("../PerformanceModal"));

type Props = {
  stats: PlayerStats | null;
  matches: MatchSummary[];
  ranked: RankedEntry[];
  region: string;
  puuid: string;
  onLoadMore: () => void;
  isLoadingMore: boolean;
  hasMore: boolean;
  tier: number;
  onTabChange: (tab: TabId) => void;
  onShowAuth: () => void;
  onTierChange: (tier: number) => void;
};

export default function OverviewTab({
  stats, matches, ranked, region, puuid,
  onLoadMore, isLoadingMore, hasMore, tier,
  onTabChange, onShowAuth,
}: Props) {
  const isMobile = useIsMobile();
  const isStacked = useIsMobile(STACK_BREAKPOINT);
  const [showPerformanceModal, setShowPerformanceModal] = useState(false);
  const [showUpgradeModal, setShowUpgradeModal] = useState(false);
  // PRO is still in testing: only admins see it, plus anyone who already subscribed
  const isAdmin = useIsAdmin();
  const showPro = isAdmin || tier > 0;
  const [bannerDismissed, setBannerDismissed] = useState(
    () => sessionStorage.getItem("upgrade_banner_dismissed") === "1"
  );

  function dismissBanner() {
    setBannerDismissed(true);
    sessionStorage.setItem("upgrade_banner_dismissed", "1");
  }

  return (
    <>
      <div style={isStacked ? styles.stackLayout : styles.gridLayout}>
        <OverviewSidebar
          stats={stats}
          matches={matches}
          ranked={ranked}
          puuid={puuid}
          onOpenPerformance={() => setShowPerformanceModal(true)}
          onViewChampions={() => onTabChange("champions")}
        />
        <div>
          {showPro && tier === 0 && !bannerDismissed && (
            <div style={styles.upgradeBanner}>
              <div style={styles.bannerLeft}>
                <span style={styles.proBadge}>PRO</span>
                <div>
                  <span style={styles.bannerTitle}>
                    Unlock AI match coaching
                  </span>
                  <span style={styles.bannerSub}>
                    $4.99/mo &middot; cancel anytime
                  </span>
                </div>
              </div>
              <div style={styles.bannerRight}>
                <button
                  style={styles.upgradeBtn}
                  onClick={() => setShowUpgradeModal(true)}
                >
                  See Plans
                </button>
                <button style={styles.dismissBtn} onClick={dismissBanner}>
                  {"\u00d7"}
                </button>
              </div>
            </div>
          )}
          {isMobile && (
            <LpSparkline puuid={puuid} onClick={() => setShowPerformanceModal(true)} />
          )}
          <MatchList
            matches={matches}
            region={region}
            puuid={puuid}
            onLoadMore={onLoadMore}
            isLoadingMore={isLoadingMore}
            hasMore={hasMore}
            aiUnlocked={isAdmin || tier === 1}
            showPro={showPro}
            onShowUpgrade={() => setShowUpgradeModal(true)}
          />
        </div>
      </div>

      {showPerformanceModal && (
        <Suspense fallback={null}>
          <PerformanceModal puuid={puuid} onClose={() => setShowPerformanceModal(false)} />
        </Suspense>
      )}

      {showUpgradeModal && (
        <UpgradeModal
          onClose={() => setShowUpgradeModal(false)}
          onShowAuth={() => { setShowUpgradeModal(false); onShowAuth(); }}
        />
      )}
    </>
  );
}

const styles: Record<string, React.CSSProperties> = {
  gridLayout: {
    display: "grid",
    // minmax(0, 1fr): a plain 1fr column can't shrink below its content, so a wide expanded
    // scoreboard would stretch the column and push the whole page sideways
    // 300px fits "Challenger 3640 LP" on one line
    gridTemplateColumns: "300px minmax(0, 1fr)",
    gap: 20,
  },
  stackLayout: {
    display: "flex",
    flexDirection: "column",
    gap: 16,
  },
  upgradeBanner: {
    background: "linear-gradient(135deg, rgba(200,155,60,0.12) 0%, rgba(200,155,60,0.04) 100%)",
    border: "1px solid rgba(200,155,60,0.25)",
    padding: "12px 16px",
    borderRadius: 4,
    marginBottom: 12,
    display: "flex",
    alignItems: "center",
    justifyContent: "space-between",
    gap: 12,
  },
  bannerLeft: {
    display: "flex",
    alignItems: "center",
    gap: 12,
  },
  proBadge: {
    background: "linear-gradient(135deg, #C89B3C, #F0E6D2)",
    color: "#1a1a1a",
    fontWeight: 800,
    fontSize: 11,
    padding: "3px 10px",
    borderRadius: 4,
    letterSpacing: 1,
    flexShrink: 0,
  },
  bannerTitle: {
    display: "block",
    color: "#F0E6D2",
    fontSize: 14,
    fontWeight: 600,
  },
  bannerSub: {
    display: "block",
    color: COLORS.textTertiary,
    fontSize: 12,
    marginTop: 2,
  },
  bannerRight: {
    display: "flex",
    alignItems: "center",
    gap: 8,
    flexShrink: 0,
  },
  upgradeBtn: {
    background: "linear-gradient(135deg, #C89B3C, #F0E6D2)",
    color: "#1a1a1a",
    border: "none",
    borderRadius: 4,
    padding: "8px 18px",
    cursor: "pointer",
    fontWeight: 700,
    fontSize: 13,
  },
  dismissBtn: {
    background: "none",
    border: "none",
    color: COLORS.textDim,
    fontSize: 18,
    cursor: "pointer",
    padding: "0 4px",
  },
};
