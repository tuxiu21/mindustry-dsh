// JSON is a YAML subset. Generate the initial profile once, preserving subsequent UI changes.
import { writeFileSync, existsSync } from 'node:fs'
const env = process.env
const patch = env.DSH_HOME + '/profiles/web/cordis.patch.yml'
if (!existsSync(patch)) {
  const provider = 'game-model'
  const model = env.GAME_MODEL
  const reasoningEffort = env.GAME_EFFORT
  const rounds = Number(env.GOAL_ROUNDS)
  if (!Number.isSafeInteger(rounds) || rounds < 1) throw Error('Invalid GOAL_ROUNDS')
  if (!['high', 'max'].includes(reasoningEffort)) throw Error('Use high or max')
  const config = [
    { id: 'agent-team', config: { maxTasks: 256, defaultEnabled: true } },
    { id: 'goal', config: { defaultMaxGoalRounds: rounds } },
    { id: 'permission', config: {
      presets: {
        'read-only': { sandbox: 'read-only', approval: 'ask' },
        'workspace-write': { sandbox: 'workspace-write', approval: 'ask' },
        'danger-full-access': { sandbox: 'danger-full-access', approval: 'never' }
      },
      defaultPreset: 'danger-full-access'
    } },
    { id: 'llm-pi-ai', config: { providers: { [provider]: {
      apiKeyEnv: 'GAME_API_KEY',
      api: 'openai-completions',
      baseURL: env.GAME_BASE_URL,
      models: [{ id: model, contextWindow: 1048576, maxTokens: 65536,
        input: ['text'], reasoningEfforts: { high: 'high', max: 'max' },
        compat: { supportsReasoningEffort: true, supportsDeveloperRole: false } }]
    } } } },
    { id: 'agent-default-model', config: { provider, model, reasoningEffort } }
  ]
  writeFileSync(patch, JSON.stringify(config, null, 2) + '\n', {mode: 0o600, flag: 'wx'})
}
