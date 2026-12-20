import { defineHandler } from "void";

const DISCORD_INVITE_URL = "https://discord.gg/5zk4xuMVkw";

export const GET = defineHandler((c) => {
  return c.redirect(DISCORD_INVITE_URL, 302);
});
