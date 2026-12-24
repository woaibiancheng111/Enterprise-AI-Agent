import { render, screen } from "@testing-library/vue";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import GatewayDecisionCard from "./GatewayDecisionCard.vue";
import { gatewayResponse } from "../test/fixtures";

describe("GatewayDecisionCard", () => {
  it("shows confirmation actions and emits confirm or cancel", async () => {
    const user = userEvent.setup();
    const { emitted } = render(GatewayDecisionCard, {
      props: { response: gatewayResponse(), busy: false }
    });

    expect(screen.getByText("等待二次确认")).toBeInTheDocument();
    expect(screen.getByText("将提交 2 天年假申请。")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "确认执行" }));
    await user.click(screen.getByRole("button", { name: "取消操作" }));

    expect(emitted().confirm).toHaveLength(1);
    expect(emitted().cancel).toHaveLength(1);
  });

  it("disables confirmation actions while a request is in flight", () => {
    render(GatewayDecisionCard, {
      props: { response: gatewayResponse(), busy: true }
    });

    expect(screen.getByRole("button", { name: "确认执行" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "取消操作" })).toBeDisabled();
  });

  it("hides actions and reports an expired confirmation when the token is gone", () => {
    render(GatewayDecisionCard, {
      props: {
        response: gatewayResponse({ confirmationToken: null }),
        busy: false
      }
    });

    expect(screen.getByText("确认已失效")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "确认执行" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "取消操作" })).not.toBeInTheDocument();
  });
});
