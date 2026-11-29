/**
 * @file LegalPage.tsx
 * @description Terms of Service and Privacy Policy pages, linked from the site footer.
 * @module frontend.pages
 */
import { Link } from "react-router-dom";
import AppHeader from "../components/AppHeader";
import { useDocumentTitle } from "../hooks/useDocumentTitle";
import { COLORS } from "../utils/colors";
import { RIOT_DISCLAIMER } from "../components/SiteFooter";

/** Shown at the top of both pages; change it whenever either text changes. */
export const LEGAL_LAST_UPDATED = "November 29, 2026";

type Section = { heading: string; body: React.ReactNode };

function LegalLayout({ title, intro, sections }: { title: string; intro: React.ReactNode; sections: Section[] }) {
  useDocumentTitle(title);
  return (
    <div style={styles.page}>
      <AppHeader />
      <article style={styles.card}>
        <h1 style={styles.title}>{title}</h1>
        <p style={styles.updated}>Last updated: {LEGAL_LAST_UPDATED}</p>
        <div style={styles.text}>{intro}</div>
        {sections.map((s, i) => (
          <section key={s.heading}>
            <h2 style={styles.heading}>{i + 1}. {s.heading}</h2>
            <div style={styles.text}>{s.body}</div>
          </section>
        ))}
      </article>
    </div>
  );
}

/** Public contact address for legal and privacy requests. */
export const CONTACT_EMAIL = "jianweisde@gmail.com";

function EmailLink() {
  return <a href={`mailto:${CONTACT_EMAIL}`} style={styles.link}>{CONTACT_EMAIL}</a>;
}

function Contact() {
  return (
    <>
      email us at <EmailLink />, or use the <strong>Feedback</strong> button in the bottom-right
      corner of every page
    </>
  );
}

export function TermsPage() {
  return (
    <LegalLayout
      title="Terms of Service"
      intro={
        <p>
          These terms apply to your use of LoL Tracker at loltracker.lol (the "Service"). By using the
          Service you agree to them. If you don't agree, please don't use the Service. Our{" "}
          <Link to="/privacy" style={styles.link}>Privacy Policy</Link> explains how we handle your data.
        </p>
      }
      sections={[
        {
          heading: "What the Service is",
          body: (
            <p>
              LoL Tracker is a free, independent fan-made website for looking up League of Legends
              players by Riot ID: ranked standings and LP history, match history and scoreboards,
              champion statistics, live games and leaderboards. Game data comes from the official
              Riot Games API. An optional paid plan ("PRO") adds AI-generated match analysis.
            </p>
          ),
        },
        {
          heading: "Riot Games",
          body: (
            <p>
              {RIOT_DISCLAIMER} Your use of League of Legends itself is governed by Riot Games' own
              terms. We show only data that the Riot Games API makes available.
            </p>
          ),
        },
        {
          heading: "Accounts",
          body: (
            <p>
              Searching players works without an account. If you create one (with a username and
              password, or by signing in with Google or Discord), you are responsible for keeping your
              password safe and for what happens under your account. You must be at least 13 years old
              (or the minimum age required in your country) to create an account. Usernames that
              impersonate others or are offensive may be changed or removed.
            </p>
          ),
        },
        {
          heading: "Acceptable use",
          body: (
            <>
              <p>When using the Service, you agree not to:</p>
              <ul style={styles.list}>
                <li>scrape, crawl or make automated bulk requests, or try to get around rate limits;</li>
                <li>attempt to break, overload or gain unauthorized access to the Service or its systems;</li>
                <li>use the Service or its data to harass, stalk or harm other players;</li>
                <li>resell or redistribute the Service or its data, or use it to cheat or gain an unfair advantage in the game;</li>
                <li>break any law or Riot Games' terms.</li>
              </ul>
              <p>We may limit, suspend or remove access for anyone who does.</p>
            </>
          ),
        },
        {
          heading: "PRO subscription",
          body: (
            <p>
              PRO is a monthly subscription (currently US$4.99 per month) billed through Stripe. It
              renews automatically each month until you cancel. You can cancel at any time from your
              account; you keep PRO until the end of the period you've paid for. Payments are not
              refunded for partial months, except where the law requires it. If we change the price, we
              will tell you before the change applies to you. AI analysis has daily usage limits.
            </p>
          ),
        },
        {
          heading: "AI analysis",
          body: (
            <p>
              AI analysis is generated automatically by a third-party language model (OpenAI) from your
              match statistics. It can be wrong or incomplete, is for entertainment and self-improvement
              only, and isn't professional advice.
            </p>
          ),
        },
        {
          heading: "Feedback",
          body: (
            <p>
              If you send us feedback or ideas, we may use them to improve the Service without any
              obligation to you.
            </p>
          ),
        },
        {
          heading: "Availability and changes",
          body: (
            <p>
              The Service is provided by an independent developer. We try to keep it running and
              accurate, but it may be unavailable, slow, or show out-of-date data, for example when the
              Riot Games API is down. We may change, add or remove features, or shut the Service down. If
              we shut down PRO, active subscriptions will be cancelled and not renewed.
            </p>
          ),
        },
        {
          heading: "Disclaimer and limitation of liability",
          body: (
            <p>
              The Service is provided "as is" and "as available", without warranties of any kind. To the
              fullest extent the law allows, we are not liable for any indirect or consequential damages,
              or for losses arising from your use of the Service, and our total liability for any claim is
              limited to the amount you paid us in the 12 months before the claim.
            </p>
          ),
        },
        {
          heading: "Changes to these terms",
          body: (
            <p>
              We may update these terms. When we do, we will change the "Last updated" date above, and
              for significant changes we will put a notice on the site. Continuing to use the Service
              after a change means you accept the new terms.
            </p>
          ),
        },
        {
          heading: "Contact",
          body: <p>Questions about these terms? Please <Contact />.</p>,
        },
      ]}
    />
  );
}

export function PrivacyPage() {
  return (
    <LegalLayout
      title="Privacy Policy"
      intro={
        <p>
          This policy explains what information LoL Tracker (loltracker.lol, the "Service") collects,
          why, and the choices you have. We collect as little as we need to run the Service, and we
          never sell your personal information. See also our{" "}
          <Link to="/terms" style={styles.link}>Terms of Service</Link>.
        </p>
      }
      sections={[
        {
          heading: "Game data from Riot Games",
          body: (
            <p>
              When anyone searches for a player, we fetch public game data for that Riot ID from the
              official Riot Games API: Riot ID, ranked standing, match history and match statistics,
              and live game information. We store some of it (match results and LP snapshots) so we can
              show LP history and load pages faster. This data is about in-game activity and is shown to
              anyone who searches for that player, the same way as on other League of Legends stat sites.
            </p>
          ),
        },
        {
          heading: "Information you give us",
          body: (
            <ul style={styles.list}>
              <li>
                <strong>Account:</strong> your username and password. Passwords are stored only as a
                one-way hash; we can't see them.
              </li>
              <li>
                <strong>Google or Discord sign-in:</strong> your account id with that provider and the
                email address it shares with us. We don't receive your Google or Discord password.
              </li>
              <li>
                <strong>Saved data:</strong> favorite players and, when you're logged in, your recent
                searches.
              </li>
              <li>
                <strong>Feedback:</strong> your message, the email address if you choose to give one,
                your username if you're logged in, the page you were on and your browser type.
              </li>
              <li>
                <strong>AI analysis questions:</strong> what you type into the AI chat (see "Services we
                use" below). We don't keep these conversations after the answer is sent.
              </li>
            </ul>
          ),
        },
        {
          heading: "Payments",
          body: (
            <p>
              PRO payments are handled entirely by Stripe. Your card details go directly to Stripe and
              never reach our servers. We keep only the Stripe customer and subscription ids and your
              subscription status, so we know whether your account has PRO. Stripe's use of your data is
              covered by the{" "}
              <a href="https://stripe.com/privacy" target="_blank" rel="noopener noreferrer" style={styles.link}>
                Stripe Privacy Policy
              </a>.
            </p>
          ),
        },
        {
          heading: "Usage statistics",
          body: (
            <p>
              To understand how the site is used, we record which pages and features are used (for
              example "a player page was viewed"), the time, the site you came from, and a random visitor
              id that your browser keeps. When that id isn't available we use a hash of your IP address
              and browser type that changes every day. We never store your raw IP address. These records
              are deleted after 180 days. We don't use third-party analytics, advertising or tracking
              services, and we don't show ads.
            </p>
          ),
        },
        {
          heading: "Cookies and local storage",
          body: (
            <p>
              We don't use tracking or advertising cookies. Your browser's local storage keeps your login
              token (it expires after 24 hours), your recent searches and the random visitor id described
              above. You can clear them at any time in your browser settings; logging out removes the
              login token.
            </p>
          ),
        },
        {
          heading: "How we use information",
          body: (
            <ul style={styles.list}>
              <li>to run the Service: show stats, keep you logged in, save your favorites and history;</li>
              <li>to provide PRO and AI analysis to subscribers;</li>
              <li>to answer feedback and fix bugs;</li>
              <li>to prevent abuse (rate limits, spam protection) and keep the Service secure;</li>
              <li>to see which features are used, so we know what to improve.</li>
            </ul>
          ),
        },
        {
          heading: "Services we use",
          body: (
            <>
              <p>We share information only with the services needed to run the site:</p>
              <ul style={styles.list}>
                <li><strong>Riot Games API</strong>: to look up game data for the players you search.</li>
                <li><strong>Amazon Web Services</strong>: hosts our servers and database in the United States.</li>
                <li><strong>Stripe</strong>: processes PRO payments.</li>
                <li><strong>Google and Discord</strong>: only if you choose to sign in with them.</li>
                <li>
                  <strong>OpenAI</strong>: when a PRO user asks for AI analysis, the relevant match
                  statistics and the question are sent to OpenAI to generate the answer. Under OpenAI's
                  API terms, this data isn't used to train their models.
                </li>
              </ul>
              <p>
                We may also disclose information if the law requires it. We don't sell or rent personal
                information to anyone.
              </p>
            </>
          ),
        },
        {
          heading: "How long we keep it",
          body: (
            <p>
              Account data is kept while your account exists. Usage statistics are deleted after 180
              days. Feedback is kept until it's dealt with and no longer needed. Game data from Riot is
              cached for as long as it's useful for showing stats and history.
            </p>
          ),
        },
        {
          heading: "Your choices and rights",
          body: (
            <p>
              You can remove favorites and clear your search history yourself, and cancel PRO at any
              time. To get a copy of your account data, correct it, or delete your account and its data,
              email <EmailLink /> (or use the Feedback button) with your username; we'll handle it
              within 30 days. Depending on where you live (for example in the
              EU, UK or California), you may have additional rights under local law, and we will honor
              them.
            </p>
          ),
        },
        {
          heading: "Children",
          body: (
            <p>
              The Service isn't directed at children under 13, and we don't knowingly collect personal
              information from them. If you believe a child has created an account, contact us and we
              will delete it.
            </p>
          ),
        },
        {
          heading: "Security",
          body: (
            <p>
              We use HTTPS everywhere, hash passwords, and limit who can access our servers. No system is
              perfectly secure, but we work to protect your information.
            </p>
          ),
        },
        {
          heading: "Changes to this policy",
          body: (
            <p>
              If we change this policy, we'll update the "Last updated" date above, and for significant
              changes we'll put a notice on the site.
            </p>
          ),
        },
        {
          heading: "Contact",
          body: <p>Questions about your privacy? Please <Contact />.</p>,
        },
      ]}
    />
  );
}

const styles: Record<string, React.CSSProperties> = {
  page: { minHeight: "100vh" },
  card: {
    maxWidth: 820,
    margin: "24px auto 0",
    padding: "36px 40px",
    background: COLORS.cardBg,
    border: `1px solid ${COLORS.cardBorder}`,
    borderRadius: 12,
    boxSizing: "border-box",
    width: "calc(100% - 32px)",
  },
  title: {
    fontSize: 28,
    color: COLORS.gold,
    margin: "0 0 6px",
  },
  updated: { fontSize: 13, color: COLORS.textDim, margin: "0 0 20px" },
  heading: { fontSize: 18, fontWeight: 700, color: COLORS.textPrimary, margin: "28px 0 8px" },
  text: { fontSize: 15, lineHeight: 1.65, color: COLORS.textSecondary },
  list: { paddingLeft: 22, margin: "8px 0" },
  link: { color: COLORS.gold },
};
