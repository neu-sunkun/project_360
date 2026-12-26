import tseslint from 'typescript-eslint'
import sonarjs from 'eslint-plugin-sonarjs'

export default [
  { ignores: ['dist/**', 'node_modules/**', 'src/**/*.test.*', 'src/testSetup.ts'] },
  { files: ['src/**/*.{ts,tsx}'], languageOptions: { parser: tseslint.parser, parserOptions: { ecmaVersion: 'latest', sourceType: 'module', ecmaFeatures: { jsx: true } } }, plugins: { sonarjs }, rules: sonarjs.configs.recommended.rules },
]
