import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { useModules } from "./useModules";

afterEach(() => vi.restoreAllMocks());
function client() {
  let handler: any;
  let rows = [{ key: "first" }];
  const api = {
    get: vi.fn(async () => ({ data: { modules: rows } })),
    interceptors: { response: { use: vi.fn((fn: any) => { handler = fn; return 7; }), eject: vi.fn() } },
  };
  return { api, rows: (next: any) => { rows = next; }, respond: (config: any) => handler({ config }) };
}
it("refreshes the shared navigation list after a successful module policy write and cleans up", async () => {
  const fixture = client();const { result, unmount } = renderHook(() => useModules(fixture.api));
  await waitFor(() => expect(result.current.modules).toEqual([{ key: "first" }]));
  fixture.rows([{ key: "changed" }]);
  act(() => { fixture.respond({ method: "patch", url: "/rbac/module-access/private" }); });
  await waitFor(() => expect(result.current.modules).toEqual([{ key: "changed" }]));
  const reads = fixture.api.get.mock.calls.length;
  act(() => { fixture.respond({ method: "patch", url: "/rbac/roles/fixture" }); });
  expect(fixture.api.get).toHaveBeenCalledTimes(reads);
  unmount();expect(fixture.api.interceptors.response.eject).toHaveBeenCalledWith(7);
  act(() => { window.dispatchEvent(new Event("focus")); });
  expect(fixture.api.get).toHaveBeenCalledTimes(reads);
});
it("focus refresh denies stale navigation on failure and supports explicit retry", async () => {
  const fixture = client();const { result } = renderHook(() => useModules(fixture.api));
  await waitFor(() => expect(result.current.loading).toBe(false));
  fixture.api.get.mockRejectedValueOnce(new Error("unavailable"));
  act(() => { window.dispatchEvent(new Event("focus")); });
  await waitFor(() => expect(result.current.error).toBeTruthy());
  expect(result.current.modules).toEqual([]);
  fixture.rows([{ key: "recovered" }]);act(() => { result.current.refresh(); });
  await waitFor(() => expect(result.current.modules).toEqual([{ key: "recovered" }]));
  expect(result.current.error).toBeNull();
});
it("an old client's late response cannot overwrite the current account's registry", async () => {
  const first = client(), second = client();let finish: any;
  first.api.get.mockImplementation(() => new Promise(resolve => { finish = resolve; }));
  second.rows([{ key: "second-account" }]);
  const { result, rerender } = renderHook(({ api }) => useModules(api), { initialProps: { api: first.api } });
  rerender({ api: second.api });
  await waitFor(() => expect(result.current.modules).toEqual([{ key: "second-account" }]));
  await act(async () => { finish({ data: { modules: [{ key: "old-account" }] } }); });
  expect(result.current.modules).toEqual([{ key: "second-account" }]);
});
