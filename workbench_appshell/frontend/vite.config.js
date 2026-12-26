import {defineConfig,loadEnv} from 'vite';
import {resolve} from 'node:path';
import react from '@vitejs/plugin-react';
import {flowableStyles} from './flowable.styles.mjs';
export default defineConfig(({mode})=>{
  const target=process.env.API_PROXY_TARGET||loadEnv(mode,'.','').API_PROXY_TARGET||'http://localhost:4000';
  return {plugins:[react()],resolve:{dedupe:['react','react-dom','react-router','react-router-dom','@testing-library/react','vitest']},css:{postcss:{plugins:[flowableStyles()]}},
    server:{port:5173,fs:{allow:[import.meta.dirname,resolve(import.meta.dirname,'../mfe-cases')]},proxy:{'/api':{target,changeOrigin:true},'/ui/cases':{target,changeOrigin:true},'/ui/admin':{target:'http://localhost:5180',rewrite:path=>path.replace(/^\/ui\/admin/,''),changeOrigin:true}}},
    test:{environment:'jsdom',setupFiles:['./flowable/workflow-platform/src/test/setup.ts'],include:['**/*.test.ts','**/*.test.tsx','../mfe-cases/**/*.test.tsx'],css:true,maxWorkers:2}};
});
