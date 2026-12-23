import { describe, it, expect, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import App from "../App";

// The header has its own tests
vi.mock("../components/AppHeader", () => ({
  default: () => <header data-testid="app-header" />,
}));

function renderAt(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  );
}

describe("Legal pages", () => {
  it("shows the Terms of Service at /terms", () => {
    renderAt("/terms");
    expect(screen.getByRole("heading", { level: 1, name: "Terms of Service" })).toBeInTheDocument();
    expect(screen.getByText(/Last updated:/)).toBeInTheDocument();
    expect(document.title).toBe("Terms of Service · LoL Tracker");
  });

  it("shows the Privacy Policy at /privacy", () => {
    renderAt("/privacy");
    expect(screen.getByRole("heading", { level: 1, name: "Privacy Policy" })).toBeInTheDocument();
    expect(screen.getByText(/never store your raw IP address/)).toBeInTheDocument();
    expect(screen.getByText(/Player\s+names, Riot IDs and account ids are not sent/)).toBeInTheDocument();
    const mail = screen.getAllByRole("link", { name: "jianweisde@gmail.com" });
    expect(mail[0]).toHaveAttribute("href", "mailto:jianweisde@gmail.com");
  });

  it("links the two pages to each other", async () => {
    renderAt("/terms");
    const article = screen.getByRole("article");
    await userEvent.click(article.querySelector('a[href="/privacy"]')!);
    expect(screen.getByRole("heading", { level: 1, name: "Privacy Policy" })).toBeInTheDocument();
  });
});

describe("SiteFooter", () => {
  it("is on every page with legal links and the Riot notice", async () => {
    renderAt("/leaderboard-does-not-matter");
    const footer = screen.getByRole("contentinfo");
    expect(footer).toHaveTextContent("isn't endorsed by Riot Games");
    await userEvent.click(screen.getByRole("link", { name: "Terms of Service" }));
    expect(screen.getByRole("heading", { level: 1, name: "Terms of Service" })).toBeInTheDocument();
  });
});
