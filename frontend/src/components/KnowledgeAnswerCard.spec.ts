import { render, screen } from "@testing-library/vue";
import { describe, expect, it, vi } from "vitest";
import KnowledgeAnswerCard from "./KnowledgeAnswerCard.vue";

describe("KnowledgeAnswerCard", () => {
  it("renders markdown as readable text and lists citations", () => {
    render(KnowledgeAnswerCard, {
      props: {
        content: "年假需**提前申请**。",
        citations: [
          {
            sourceFile: "leave.md",
            sourceType: "upload",
            score: 0.91,
            highlight: "提前申请",
            chunkIndex: 0,
            content: "员工请年假应提前申请。"
          }
        ]
      }
    });

    expect(screen.getByText("提前申请")).toBeInTheDocument();
    expect(screen.getByText("查看 1 条参考来源")).toBeInTheDocument();
    expect(screen.getByText("leave.md · 片段 1")).toBeInTheDocument();
    expect(screen.getByText("员工请年假应提前申请。")).toBeInTheDocument();
  });

  it("strips unsafe HTML from model output", () => {
    render(KnowledgeAnswerCard, {
      props: {
        content: '请阅读制度。<img src="x" onerror="alert(1)"><script>alert(1)</script>'
      }
    });

    expect(screen.getByText("请阅读制度。")).toBeInTheDocument();
    expect(document.querySelector("script")).toBeNull();
    expect(document.querySelector("img")?.getAttribute("onerror")).toBeNull();
  });

  it("attaches fallthrough class attributes to its single root element without Vue warnings", () => {
    const warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
    try {
      const { container } = render(KnowledgeAnswerCard, {
        attrs: { class: "message-stream" },
        props: {
          content: "回答内容。",
          citations: []
        }
      });

      const root = container.firstElementChild;
      expect(root).not.toBeNull();
      expect(root?.classList.contains("knowledge-answer")).toBe(true);
      expect(root?.classList.contains("message-stream")).toBe(true);
      expect(warnSpy).not.toHaveBeenCalled();
    } finally {
      warnSpy.mockRestore();
    }
  });
});
