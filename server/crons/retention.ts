import { runRetentionCleanup } from "../src/admin/routes/gc";
import type { Env } from "../src/types";

export const cron = "0 * * * *";

export default async function retention(
  controller: ScheduledController,
  env: Env,
  _ctx: ExecutionContext,
): Promise<void> {
  await runRetentionCleanup(
    env,
    new Date(controller.scheduledTime).toISOString(),
  );
}
