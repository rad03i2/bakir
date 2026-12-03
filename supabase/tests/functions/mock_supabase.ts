// عميل Supabase وهمي لاختبار دوال Edge محلياً بلا شبكة.
// deno-lint-ignore-file no-explicit-any
export const state: {
  tokens: Map<string, string>;
  calls: { kind: string; args: any }[];
  keys: string[];
  rpc: (name: string, args: any) => Promise<{ data: any; error: any }>;
  createUser: (args: any) => Promise<{ data: any; error: any }>;
  updateUser: (id: string, attrs: any) => Promise<{ error: any }>;
} = {
  tokens: new Map(),
  calls: [],
  keys: [],
  rpc: async () => ({ data: null, error: null }),
  createUser: async () => ({ data: { user: { id: "new-user" } }, error: null }),
  updateUser: async () => ({ error: null }),
};

export function createClient(_url: string, key: string, _opts?: unknown) {
  state.keys.push(key);
  return {
    auth: {
      getUser: async (token: string) => {
        state.calls.push({ kind: "getUser", args: token });
        const id = state.tokens.get(token);
        return id ? { data: { user: { id } }, error: null } : { data: { user: null }, error: { message: "bad token" } };
      },
      admin: {
        createUser: async (args: any) => {
          state.calls.push({ kind: "createUser", args });
          return await state.createUser(args);
        },
        deleteUser: async (id: string) => {
          state.calls.push({ kind: "deleteUser", args: id });
          return { error: null };
        },
        updateUserById: async (id: string, attrs: any) => {
          state.calls.push({ kind: "updateUserById", args: { id, attrs } });
          return await state.updateUser(id, attrs);
        },
      },
    },
    rpc: async (name: string, args: any) => {
      state.calls.push({ kind: "rpc:" + name, args });
      return await state.rpc(name, args);
    },
  };
}
