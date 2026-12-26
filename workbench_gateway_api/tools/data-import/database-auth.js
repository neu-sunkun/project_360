// Connection settings for node-postgres. On AWS (DATABASE_AUTH=iam) the URL carries no password: each new
// connection gets a fresh 15-minute RDS IAM token signed with the pod's IRSA role. Locally (DATABASE_AUTH unset)
// the URL's password is used, as before.
const { createRequire } = require("node:module");
const path = require("node:path");

const toolRequire = createRequire(path.resolve(__dirname, "package.json"));

function iamEnabled(env = process.env) {
  if (![undefined, "", "password", "iam"].includes(env.DATABASE_AUTH)) {
    throw new Error("DATABASE_AUTH must be iam or password");
  }
  return env.DATABASE_AUTH === "iam";
}

// Checks the URL's credentials against the authentication mode: IAM URLs must not carry a password.
function checkCredentials(url, env = process.env) {
  const value = url instanceof URL ? url : new URL(url);
  if (!value.username) throw new Error("Database URL must name its login");
  if (iamEnabled(env) ? value.password : !value.password) {
    throw new Error(iamEnabled(env) ? "IAM database URLs must not contain a password" : "Database URL password required");
  }
  return value;
}

function iamTokenProvider(url, env = process.env, Signer = toolRequire("@aws-sdk/rds-signer").Signer) {
  const value = checkCredentials(url, env);
  const region = env.AWS_REGION || env.AWS_DEFAULT_REGION;
  if (!region) throw new Error("AWS_REGION is required for IAM database authentication");
  const signer = new Signer({
    hostname: value.hostname,
    port: Number(value.port || 5432),
    username: decodeURIComponent(value.username),
    region,
  });
  // node-postgres calls this for every new connection, so a token is never reused after it expires.
  return () => signer.getAuthToken();
}

// Client settings for a URL. Under IAM the URL is parsed here rather than passed as connectionString:
// node-postgres lets connection-string values override explicit settings, which would replace the token
// function with the URL's empty password.
function clientSettings(url, env = process.env, options = {}) {
  checkCredentials(url, env);
  const { Signer, ...rest } = options;
  if (!iamEnabled(env)) return { connectionString: String(url), ...rest };
  const { parse } = toolRequire("pg-connection-string");
  return { ...parse(String(url)), ...rest, password: iamTokenProvider(url, env, Signer) };
}

module.exports = { iamEnabled, checkCredentials, iamTokenProvider, clientSettings };
