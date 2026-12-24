import { mkdir } from "node:fs/promises";
import path from "node:path";
import { chromium, devices } from "playwright";

const store = process.env.UI_MEDIA_DIR || "/cursor/stores/bc-6e0190cb-0255-425a-af64-4419fbb185b0/media/ui-redesign";
const afterBase = process.env.AFTER_URL || "http://127.0.0.1:5173";
const beforeBase = process.env.BEFORE_URL || "http://127.0.0.1:5174";
const password = "123456";

const roles = [
  { tag: "login", path: "/login" },
  { tag: "assistant-zhangsan", path: "/", user: "zhangsan" },
  { tag: "assistant-confirmation", path: "/", user: "zhangsan", chat: "我想申请交通费报销 80 元，说明：12月交通费", afterOnly: true },
  { tag: "people", path: "/people", user: "zhangsan" },
  { tag: "tickets", path: "/tickets", user: "zhangsan" },
  { tag: "approvals", path: "/approvals", user: "demo_manager" },
  { tag: "operations-hr", path: "/operations", user: "hr_admin" },
  { tag: "operations-admin", path: "/operations", user: "admin" },
  { tag: "users", path: "/users", user: "admin" },
  { tag: "knowledge", path: "/knowledge", user: "admin" },
  { tag: "integrations", path: "/integrations", user: "admin" }
];

async function login(page, base, username) {
  await page.goto(`${base}/login`, { waitUntil: "domcontentloaded" });
  await page.getByLabel("账号").fill(username);
  await page.getByLabel("密码").fill(password);
  await page.getByRole("button", { name: "登录" }).click();
  await page.waitForURL(url => !url.pathname.includes("/login"), { timeout: 25000 });
}

async function captureOne(browser, label, base, item, viewport, outfile) {
  if (label === "before" && item.afterOnly) return;
  const context = await browser.newContext(viewport);
  const page = await context.newPage();
  try {
    if (!item.user) {
      await page.goto(`${base}/login`, { waitUntil: "domcontentloaded" });
    } else {
      await login(page, base, item.user);
      await page.goto(`${base}${item.path}`, { waitUntil: "domcontentloaded" });
      await page.waitForTimeout(600);
      if (item.chat && label === "after") {
        const input = page.getByLabel("输入问题");
        await input.fill(item.chat);
        await page.getByRole("button", { name: "发送" }).click();
        await page.getByText("等待二次确认", { timeout: 30000 }).waitFor();
        await page.waitForTimeout(500);
      }
    }
    await page.waitForTimeout(300);
    await page.screenshot({ path: outfile, fullPage: true });
  } finally {
    await context.close();
  }
}

async function captureSet(browser, label, base, desktopDir, mobileDir) {
  for (const item of roles) {
    console.log(`[${label}] ${item.tag}`);
    await captureOne(browser, label, base, item, { viewport: { width: 1280, height: 800 } }, path.join(desktopDir, `${item.tag}-desktop.png`));
    await captureOne(browser, label, base, item, devices["iPhone 13"], path.join(mobileDir, `${item.tag}-mobile.png`));
  }
}

async function recordMotion(browser, outFile) {
  const videoDir = path.join(path.dirname(outFile), ".video-tmp");
  await mkdir(videoDir, { recursive: true });
  const context = await browser.newContext({
    viewport: { width: 1280, height: 800 },
    recordVideo: { dir: videoDir, size: { width: 1280, height: 800 } }
  });
  const page = await context.newPage();
  await login(page, afterBase, "zhangsan");
  await page.goto(`${afterBase}/`, { waitUntil: "domcontentloaded" });
  await page.getByRole("link", { name: "查制度" }).click();
  await page.waitForURL("**/policy");
  await page.getByRole("link", { name: /咨询/ }).click();
  await page.waitForURL("**/");
  const input = page.getByLabel("输入问题");
  await input.fill("我想申请交通费报销 80 元，说明：12月交通费");
  await page.getByRole("button", { name: "发送" }).click();
  await page.getByText("等待二次确认", { timeout: 30000 }).waitFor();
  await page.waitForTimeout(900);
  const video = page.video();
  await context.close();
  if (video) {
    const temp = await video.path();
    const { rename } = await import("node:fs/promises");
    await rename(temp, outFile);
  }
}

const beforeDesktop = path.join(store, "before", "desktop");
const beforeMobile = path.join(store, "before", "mobile");
const afterDesktop = path.join(store, "after", "desktop");
const afterMobile = path.join(store, "after", "mobile");

await mkdir(beforeDesktop, { recursive: true });
await mkdir(beforeMobile, { recursive: true });
await mkdir(afterDesktop, { recursive: true });
await mkdir(afterMobile, { recursive: true });

const browser = await chromium.launch({ headless: true });

console.log("Capturing before…");
await captureSet(browser, "before", beforeBase, beforeDesktop, beforeMobile);
console.log("Capturing after…");
await captureSet(browser, "after", afterBase, afterDesktop, afterMobile);
console.log("Recording motion…");
await recordMotion(browser, path.join(store, "after", "motion-demo.webm"));

await browser.close();
console.log("Done:", store);