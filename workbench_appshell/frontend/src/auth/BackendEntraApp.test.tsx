// @vitest-environment jsdom
import React from 'react';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import {cleanup,render,screen} from '@testing-library/react';
const {get}=vi.hoisted(()=>({get:vi.fn()}));
vi.mock('./apiClient',()=>({createApiClient:()=>({get}),clearCurrentSessionId:vi.fn()}));
vi.mock('../App',()=>({WorkbenchRoutes:()=> <div>Authenticated Workbench</div>}));
import BackendEntraApp from './BackendEntraApp';
afterEach(cleanup);beforeEach(()=>{get.mockReset();});
it('offers fresh sign-in as well as retry when session validation is unavailable',async()=>{get.mockRejectedValue({response:{status:503}});render(<BackendEntraApp/>);expect(await screen.findByRole('button',{name:'Sign in again'})).toBeTruthy();expect(screen.getByRole('button',{name:'Retry'})).toBeTruthy();});
it('keeps access denial distinct from a renewable sign-in failure',async()=>{get.mockRejectedValue({response:{status:403}});render(<BackendEntraApp/>);expect(await screen.findByRole('alert')).toBeTruthy();expect(screen.queryByRole('button',{name:'Sign in again'})).toBeNull();});
it('offers normal sign-in for expired sessions',async()=>{get.mockRejectedValue({response:{status:401}});render(<BackendEntraApp/>);expect(await screen.findByRole('button',{name:'Sign in with Microsoft Entra ID'})).toBeTruthy();});
it('keeps successfully authenticated sessions in the workspace',async()=>{get.mockResolvedValue({data:{oid:'synthetic-owner'}});render(<BackendEntraApp/>);expect(await screen.findByText('Authenticated Workbench')).toBeTruthy();});
