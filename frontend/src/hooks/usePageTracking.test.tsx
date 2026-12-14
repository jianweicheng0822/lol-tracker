import { describe, it, expect, vi, beforeEach } from "vitest";
import { renderHook, fireEvent } from "@testing-library/react";
import type { ReactNode } from "react";
import { MemoryRouter } from "react-router-dom";
import { onFirstHumanInput, usePageTracking } from "./usePageTracking";
import * as api from "../api";

vi.mock("../api", () => ({ trackPageView: vi.fn(), trackEngaged: vi.fn() }));

function wrapper({ children }: { children: ReactNode }) {
  return <MemoryRouter initialEntries={["/player/NA/a/b"]}>{children}</MemoryRouter>;
}

describe("onFirstHumanInput", () => {
  it("fires once, on the first trusted event only", () => {
    const send = vi.fn();
    const listener = onFirstHumanInput(send);
    listener({ isTrusted: false });
    expect(send).not.toHaveBeenCalled();
    listener({ isTrusted: true });
    listener({ isTrusted: true });
    expect(send).toHaveBeenCalledTimes(1);
  });
});

describe("usePageTracking", () => {
  beforeEach(() => vi.clearAllMocks());

  it("sends the page view", () => {
    renderHook(() => usePageTracking(true), { wrapper });
    expect(api.trackPageView).toHaveBeenCalledWith("player", null);
  });

  it("ignores input a script dispatched", () => {
    renderHook(() => usePageTracking(true), { wrapper });
    // jsdom events are untrusted, like events a scraper's script would dispatch
    fireEvent.pointerDown(window);
    fireEvent.keyDown(window, { key: "a" });
    expect(api.trackEngaged).not.toHaveBeenCalled();
  });

  it("sends nothing when disabled", () => {
    renderHook(() => usePageTracking(false), { wrapper });
    expect(api.trackPageView).not.toHaveBeenCalled();
  });
});
