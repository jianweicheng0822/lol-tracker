import { describe, it, expect } from "vitest";
import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Link, MemoryRouter } from "react-router-dom";
import StaleDataNotice from "./StaleDataNotice";
import { STALE_DATA_EVENT } from "../api";
import { formatAge } from "../utils/time";

function fireStale(at: number) {
  act(() => {
    window.dispatchEvent(new CustomEvent(STALE_DATA_EVENT, { detail: at }));
  });
}

function renderNotice() {
  return render(
    <MemoryRouter initialEntries={["/player/NA/a/b"]}>
      <Link to="/leaderboard">Leaderboard</Link>
      <StaleDataNotice />
    </MemoryRouter>,
  );
}

describe("formatAge", () => {
  it("rounds to minutes, then hours", () => {
    expect(formatAge(10_000)).toBe("1 minute");
    expect(formatAge(5 * 60_000)).toBe("5 minutes");
    expect(formatAge(60 * 60_000)).toBe("1 hour");
    expect(formatAge(3 * 60 * 60_000)).toBe("3 hours");
  });
});

describe("StaleDataNotice", () => {
  it("shows nothing until a stale response arrives", () => {
    renderNotice();
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it("shows the age of the oldest stale data", () => {
    renderNotice();
    fireStale(Date.now() - 5 * 60_000);
    fireStale(Date.now() - 20 * 60_000);
    fireStale(Date.now() - 2 * 60_000);
    expect(screen.getByRole("status")).toHaveTextContent("from 20 minutes ago");
  });

  it("can be dismissed", async () => {
    const user = userEvent.setup();
    renderNotice();
    fireStale(Date.now() - 5 * 60_000);
    await user.click(screen.getByRole("button", { name: "Dismiss" }));
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it("goes away when the user opens another page", async () => {
    const user = userEvent.setup();
    renderNotice();
    fireStale(Date.now() - 5 * 60_000);
    expect(screen.getByRole("status")).toBeInTheDocument();
    await user.click(screen.getByRole("link", { name: "Leaderboard" }));
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });
});
