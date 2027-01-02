// Checks the page in Chrome with a pretend phone and clock.  Run:  node tests/test.cjs [folder for screenshots]
const assert = require("node:assert/strict"), path = require("node:path");
const { chromium } = require(process.env.PLAYWRIGHT || "playwright");
const shots = process.argv[2], page_ = "file://" + path.join(__dirname, "../index.html");

(async () => {
  const browser = await chromium.launch({ channel: "chrome" });
  const context = await browser.newContext({ viewport: { width: 390, height: 800 }, hasTouch: true });
  const page = await context.newPage(), errors = [];
  page.on("pageerror", e => errors.push(e.message));
  await page.clock.install({ time: new Date(2026, 11, 30, 9, 0) });
  await page.addInitScript(() => {
    window.phone = { alerts: [], cleared: [], inbox: "[]", block: "",
      load: () => localStorage.getItem("t"), save: v => { localStorage.setItem("t", v); return true; },
      setAlerts: j => { phone.alerts = JSON.parse(j); }, clearAlert: id => phone.cleared.push(id),
      takeInbox: () => { const i = phone.inbox; phone.inbox = "[]"; return i; }, blocked: () => phone.block, played: [], files: [], mic: false,
      mayRecord: () => phone.mic, askToRecord: () => { phone.mic = true; }, record: id => !!phone.files.push(id), stopRecording: id => phone.files.includes(id),
      play: id => phone.played.push(id), stopPlaying() {}, deleteVoice: id => { phone.files = phone.files.filter(f => f !== id); }, allow: () => { phone.asked = true; } };
  });
  await page.goto(page_);
  const alerts = () => page.evaluate(() => phone.alerts);
  const press = (id, action, day) => page.evaluate(x => { phone.inbox = JSON.stringify([x]); tabu.refresh(); }, { id, action, day });
  const button = name => page.getByRole("button", { name, exact: true });
  const box = name => page.getByRole("checkbox", { name, exact: true });
  const shot = async name => { if (shots) await page.screenshot({ path: `${shots}/${name}.png` }); };
  const tab = name => page.locator("nav").getByText(name).click();

  // late Fajr with a reason -> alert next morning with that reason
  assert.deepEqual(await alerts(), []);
  await shot("1-today");
  await button("Fajr: late or missed").click();
  await button("Late").click(); await button("Overslept").click(); await shot("2-reason");
  await button("Save").click();
  let [a] = await alerts();
  assert.equal(`${a.title}|${a.day} ${a.time}|${a.repeat}|${a.note}`, "Pray Fajr|2026-12-31 05:45|until|Last time: late. Reason: Overslept");
  await press("fajr", "dismiss", "2026-12-31");
  assert.deepEqual(await alerts(), [], "dismiss stops it");

  // daily alarm: dismiss skips only the next day; done keeps it
  await tab("Alerts"); await page.getByRole("switch", { name: "Fajr alert every day" }).click(); await shot("3-alerts");
  assert.equal((await alerts())[0].day, "2026-12-31");
  await page.clock.setFixedTime(new Date(2026, 11, 31, 5, 46));
  await press("fajr", "dismiss", "2026-12-31");
  assert.equal((await alerts())[0].day, "2027-01-02");
  await page.locator("[data-do=alert][data-id=fajr]").click(); await button("Turn tomorrow's alert back on").click();
  assert.equal((await alerts())[0].day, "2027-01-01");
  await tab("Today"); await box("Fajr").click();
  assert.equal(await box("Fajr").getAttribute("aria-checked"), "true");
  await page.clock.setFixedTime(new Date(2027, 0, 1, 5, 50));
  await press("fajr", "done", "2027-01-01");
  assert.equal(await box("Fajr").getAttribute("aria-checked"), "true", "done from the alert ticks the new day");

  // counter
  await button("Add a daily task").click(); await page.getByLabel("Name").fill("Durud <b>");
  await page.getByRole("switch", { name: /Count it/ }).click(); await page.getByLabel("How many each day?").fill("3"); await shot("4-new-daily");
  await button("Save").click(); await button("Count Durud <b>").click();
  for (let i = 0; i < 2; i++) await page.locator(".tap").click();
  await shot("5-counter"); await page.locator(".tap").click(); await button("Back").click();
  await page.locator('[role=checkbox][aria-label="Durud <b>"][aria-checked=true]').waitFor({ timeout: 3000 });

  // to-do with an alert tomorrow
  await tab("To-do"); await button("Add a task").click(); await page.getByLabel("What do you need to do?").fill("Go to the bazar");
  await page.getByRole("switch", { name: "Alert me" }).click();
  const time = () => page.getByLabel("Time").inputValue();
  assert.equal(await time(), "10:00", "a time still to come is kept");
  await page.getByLabel("Time").fill("05:00"); await page.getByText("5:00 AM has already passed today. Changed to 5:55 AM.").waitFor();
  assert.equal(await time(), "05:55");
  await button("Tomorrow").click(); await page.getByLabel("Time").fill("05:00"); assert.equal(await time(), "05:00", "any time is fine tomorrow");
  await page.clock.setFixedTime(new Date(2027, 0, 1, 11, 59)); await page.locator("#sheet").getByRole("button", { name: "Today" }).click(); assert.equal(await time(), "12:05"); await shot("6-today-time");
  await page.clock.setFixedTime(new Date(2027, 0, 1, 12, 10)); await button("Save").click(); await page.getByText("Changed to 12:15 PM").waitFor();
  await page.clock.setFixedTime(new Date(2027, 0, 1, 23, 57)); await button("Save").click(); assert.equal(await time(), "23:59", "never past midnight");
  await page.clock.setFixedTime(new Date(2027, 0, 1, 5, 50));
  await button("Tomorrow").click(); await page.getByLabel("Time").fill("17:15"); await shot("6-new-todo"); await button("Save").click();
  a = (await alerts()).find(x => x.repeat === "once");
  assert.equal(`${a.title} ${a.day} ${a.time}`, "Go to the bazar 2027-01-02 17:15");
  await shot("7-todo"); await press(a.id, "done", a.day);
  assert.equal((await alerts()).length, 1);

  // own voice: recorded from inside a task, kept with that task, removed everywhere when deleted
  await tab("To-do"); await button("Add a task").click(); await page.getByLabel("What do you need to do?").fill("Call home");
  await button("Tomorrow").click(); await page.getByRole("switch", { name: "Alert me" }).click(); await button("Record my voice").click();
  await button("Record").click(); await page.getByText("Allow the microphone").waitFor(); await button("Record").click(); await shot("11-recording");
  await page.getByRole("button", { name: "Stop" }).click(); await button("Save").click(); await page.getByText("Write a name first").waitFor();
  await page.getByLabel("Name").fill("Call mum"); await shot("12-recorded"); await button("Save").click();
  assert.equal(await page.getByLabel("What do you need to do?").inputValue(), "Call home", "the task is still there after recording");
  assert.equal(await button("Call mum").getAttribute("aria-pressed"), "true"); await shot("13-sound"); await button("Save").click();
  const voice = (await alerts()).find(x => x.title === "Call home").voice; assert.ok(voice);
  await tab("Alerts"); await page.locator("[data-do=alert][data-id=fajr]").click(); await button("Call mum").click(); await button("Save").click();
  a = (await alerts()).find(x => x.id === "fajr"); assert.equal(a.voice, voice); assert.equal(a.usual, voice); await shot("14-voices");
  // hold a recording in a sound list: rename, record again, cancel
  const hold = async name => { const r = await button(name).boundingBox(); await page.mouse.move(r.x + 20, r.y + 20); await page.mouse.down(); await page.getByRole("heading", { name: "Change recording" }).waitFor(); await page.mouse.up(); };
  await page.locator("[data-do=alert][data-id=dhuhr]").click(); await hold("Call mum"); await shot("15-hold");
  await page.getByLabel("Name").fill("Ring mum"); await button("Save").click();
  assert.equal(await button("Phone alarm").getAttribute("aria-pressed"), "true", "holding does not choose the recording");
  await hold("Ring mum"); await button("Record again").click(); await button("Cancel").click();
  assert.deepEqual(await page.evaluate(() => phone.files), [voice], "cancel keeps the old sound"); await shot("16-hint");
  await hold("Ring mum"); await button("Record again").click(); await page.getByRole("button", { name: "Stop" }).click(); await page.getByLabel("Name").fill("Call mum"); await button("Save").click();
  await button("Call mum").click(); await button("Save").click();
  const files = await page.evaluate(() => phone.files); assert.equal(files.length, 1); assert.notEqual(files[0], voice);
  assert.ok((await alerts()).filter(x => x.voice).length >= 2 && (await alerts()).every(x => !x.voice || x.voice === files[0]), "alarms use the new sound");
  await page.locator("[data-do=alert][data-id=dhuhr]").click(); await hold("Call mum"); await button("Delete this recording").click(); await button("Tap again to delete").click();
  assert.equal(await button("Phone alarm").getAttribute("aria-pressed"), "true"); assert.equal(await button("Call mum").count(), 0); assert.deepEqual(await page.evaluate(() => phone.files), []);
  await page.locator("#sheet").getByRole("button", { name: "Record my voice" }).click(); await button("Record").click(); await page.getByRole("button", { name: "Stop" }).click(); await page.getByLabel("Name").fill("Call mum"); await button("Save").click(); await button("Save").click();
  const [kept] = await page.evaluate(() => phone.files);
  await button("Record my voice").click(); await button("Record").click(); await button("Cancel").click();
  assert.deepEqual(await page.evaluate(() => phone.files), [kept], "a cancelled recording is deleted");
  await button("Change Call mum").click(); await button("Delete this recording").click(); await button("Tap again to delete").click();
  assert.ok((await alerts()).every(x => x.voice === "")); assert.deepEqual(await page.evaluate(() => phone.files), []);

  // reasons: own ones are suggested later, hold deletes, Progress shows each one once with its times
  await page.clock.setFixedTime(new Date(2027, 0, 1, 22, 0));
  await tab("Today"); await button("Dhuhr: late or missed").click(); await button("Missed").click();
  const why = page.getByLabel("What was the reason?"), chip = name => page.locator("#sheet .chips").getByRole("button", { name, exact: true });
  await why.fill("Guests <b> came"); await button("Save").click();
  await button("Asr: late or missed").click(); await button("Late").click(); await chip("Guests <b> came").click();
  assert.equal(await why.inputValue(), "Guests <b> came"); await shot("17-suggested"); await button("Save").click();
  await button("Isha: late or missed").click(); await button("Late").click(); await why.fill(" guests <b>  came. "); await button("Save").click();
  const holdReason = async name => { const r = await chip(name).boundingBox(); await page.mouse.move(r.x + 20, r.y + 20); await page.mouse.down(); await page.getByText("from this list?").waitFor(); await page.mouse.up(); };
  await button("Maghrib: late or missed").click(); await button("Late").click();
  assert.equal(await page.locator("#sheet [data-field=why][data-v]").count(), 6, "the same reason is suggested once");
  await holdReason("Guests <b> came"); await shot("18-delete-reason"); assert.equal(await why.inputValue(), "", "holding does not choose the reason");
  await button("Keep").click(); assert.equal(await chip("Guests <b> came").count(), 1);
  await holdReason("Guests <b> came"); await button("Delete").click(); assert.equal(await chip("Guests <b> came").count(), 0);
  await holdReason("Forgot"); await button("Delete").click(); assert.equal(await chip("Forgot").count(), 0);
  const reopen = id => page.locator(`.body[data-do=item][data-id=${id}]`).click();
  await why.fill("x".repeat(300)); await button("Save").click();
  await reopen("maghrib"); await shot("19-long-reason");
  assert.ok(await page.evaluate(() => $("sheet").scrollWidth <= $("sheet").clientWidth), "a long reason fits"); await button("Save").click();
  await reopen("isha"); await button("Save").click();
  await reopen("maghrib"); assert.equal(await chip("Guests <b> came").count(), 0, "saving an old day again does not bring it back");
  await why.fill("Guests <b> came"); await button("Save").click();
  await reopen("maghrib"); assert.equal(await page.locator("#sheet [data-field=why][data-v]").count(), 5, "writing it again brings it back"); await button("Save").click();
  await tab("Progress");
  const group = page.locator(".why", { hasText: /guests/i }); assert.equal(await group.count(), 1); assert.equal(await group.locator("small").count(), 4);
  await page.evaluate(() => { for (const d of ["2026-12-27", "2026-12-28"]) state.log[d] = { dhuhr: { s: "late", why: "guests <b> came" } }; draw(); });
  assert.equal(await group.locator("small").count(), 5); await button("Show all 6").click(); assert.equal(await group.locator("small").count(), 6); await button("Show less").click();
  await page.clock.setFixedTime(new Date(2027, 0, 1, 5, 50));

  // progress, saving, back button, blocked alerts, dark mode
  await tab("Progress"); await page.locator("main").getByText("Overslept").waitFor(); await page.locator("main").evaluate(m => { m.scrollTop = m.scrollHeight; }); await shot("8-progress");
  assert.equal(await page.evaluate(() => [tabu.back(), tabu.back()].join()), "true,false");
  await page.evaluate(() => { phone.block = "notifications"; tabu.refresh(); }); await page.getByText("blocking alerts").waitFor();
  await page.reload(); assert.equal(await box("Fajr").getAttribute("aria-checked"), "true");
  await page.emulateMedia({ colorScheme: "dark" }); await shot("9-dark");
  await page.setViewportSize({ width: 320, height: 640 });
  for (const t of ["Today", "To-do", "Progress", "Alerts"]) { await tab(t); assert.ok(await page.evaluate(() => $("main").scrollWidth <= innerWidth), t + " fits 320px"); await shot("10-small-" + t); }
  assert.deepEqual(errors, []);
  await browser.close(); console.log("all checks passed");
})().catch(e => { console.error(e); process.exit(1); });
