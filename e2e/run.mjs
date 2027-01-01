// Installs the plugin in a new Gephi and uses it as a person would. Nothing reaches the internet.
//   JAVA_HOME=/path/to/jdk17 GEPHI=/path/to/gephi-0.11.4 DISPLAY=:99 node e2e/run.mjs
import { execFileSync, spawn } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

import { startProxy } from "./servers.mjs";

const PROXY = 18183;
const root = path.resolve(import.meta.dirname, "..");
const shots = path.join(root, "target/e2e");
const { GEPHI, JAVA_HOME } = process.env;
const jdk = (tool, ...args) => execFileSync(path.join(JAVA_HOME, "bin", tool), args, { stdio: ["ignore", "ignore", "inherit"] });

const home = fs.mkdtempSync(path.join(os.tmpdir(), "gephi-automatio-"));
const user = path.join(home, "user");
const preferences = path.join(user, "config/Preferences/org/netbeans");
fs.mkdirSync(preferences, { recursive: true });
fs.mkdirSync(shots, { recursive: true });
fs.writeFileSync(
  path.join(preferences, "core.properties"),
  `proxyType=2\nuseProxyAllProtocols=true\nproxyHttpHost=127.0.0.1\nproxyHttpPort=${PROXY}\nproxyHttpsHost=127.0.0.1\nproxyHttpsPort=${PROXY}\n`,
);
// Otherwise Gephi asks for permission to report use, in front of its window.
const gephi = path.join(user, "config/Preferences/org/gephi/desktop");
fs.mkdirSync(gephi, { recursive: true });
fs.writeFileSync(path.join(gephi, "branding.properties"), "disable_all_tracking=true\nanalytics_consent_shown=true\n");
const plugin = fs.readdirSync(path.join(root, "target")).find((name) => name.endsWith(".nbm"));

const cert = startProxy(PROXY, home);
const trust = path.join(home, "trust.p12");
jdk("keytool", "-importcert", "-noprompt", "-alias", "test", "-file", cert, "-keystore", trust, "-storepass", "changeit");

// The driver is loaded into Gephi as an agent, so it sees the real window.
const classes = path.join(home, "classes");
const jars = ["platform/lib", "platform/core", "platform/modules", "gephi/modules"]
  .map((dir) => path.join(GEPHI, dir))
  .flatMap((dir) => fs.readdirSync(dir).filter((name) => name.endsWith(".jar")).map((name) => path.join(dir, name)));
jars.push(...fs.readdirSync(path.join(GEPHI, "gephi/modules/ext"), { recursive: true })
  .filter((name) => name.endsWith(".jar"))
  .map((name) => path.join(GEPHI, "gephi/modules/ext", name)));
jdk("javac", "-nowarn", "-proc:none", "-cp", jars.join(":"), "-d", classes, path.join(root, "e2e/Agent.java"), path.join(root, "e2e/Drive.java"));
fs.writeFileSync(path.join(home, "manifest"), "Premain-Class: Agent\n");
const agent = path.join(home, "agent.jar");
jdk("jar", "cfm", agent, path.join(home, "manifest"), "-C", classes, "Agent.class");

const run = (phase) =>
  new Promise((resolve) => {
    const result = path.join(home, `${phase}.txt`);
    const args = [
      "--nosplash",
      "--userdir", user,
      "--cachedir", path.join(home, "cache"),
      "-J-Xmx1500m",
      "-J-Dnetbeans.logger.console=true",
      `-J-Djavax.net.ssl.trustStore=${trust}`,
      "-J-Djavax.net.ssl.trustStorePassword=changeit",
      `-J-javaagent:${agent}=${[classes, phase, shots, PROXY, result, path.join(root, "target", plugin)].join(",")}`,
    ];
    const child = spawn(path.join(GEPHI, "bin/gephi"), args, {
      cwd: home,
      detached: true,
      stdio: ["ignore", fs.openSync(path.join(shots, `${phase}.log`), "w"), fs.openSync(path.join(shots, `${phase}.err`), "w")],
      env: { ...process.env, HOME: home },
    });
    const limit = setTimeout(() => process.kill(-child.pid, "SIGKILL"), 400_000);
    child.on("exit", () => {
      clearTimeout(limit);
      const text = fs.existsSync(result) ? fs.readFileSync(result, "utf8") : "No result\n";
      console.log(text);
      resolve(text.endsWith(`PASS ${phase}\n`));
    });
  });

let passed = true;
for (const phase of ["install", "first", "second"]) passed = passed && (await run(phase));
const problems = fs.readdirSync(shots)
  .filter((name) => /\.(log|err)$/.test(name))
  .flatMap((name) => fs.readFileSync(path.join(shots, name), "utf8").split("\n"))
  .filter((line) => /automatio/i.test(line) && /\b(WARNING|SEVERE)\b|^\s+at ai\.automatio/.test(line));
console.log(problems.join("\n"));
fs.rmSync(home, { recursive: true });
process.exit(passed && problems.length === 0 ? 0 : 1);
