import { test } from 'node:test';
import assert from 'node:assert/strict';
import { passwordError } from './passwordPolicy.js';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

test('password policy preserves spaces, enforces complexity and UTF-8 byte limit', () => {
    const raw = ' Password123 ';
    assert.equal(passwordError(raw), null);
    assert.ok(passwordError('Abc123'));
    assert.ok(passwordError('password123'));
    assert.ok(passwordError('PASSWORD123'));
    assert.ok(passwordError('PasswordOnly'));
    assert.equal(passwordError('Aa1' + 'đ'.repeat(34)), null);
    assert.equal(passwordError('Aa1' + 'x'.repeat(69)), null);
    assert.ok(passwordError('Aa1' + 'đ'.repeat(35)));
    assert.ok(passwordError('Aa1' + 'x'.repeat(70)));
    assert.ok(passwordError('Password123\n'));
});

test('managed user form sends the exact password and blocks invalid input', () => {
    const sent = [], warnings = [];
    const form = { username: ' warehouse ', password: ' Password123 ', role: 'ThuKho', isActive: true };
    const source = readFileSync(new URL('../features/admin/UserManagement.jsx', import.meta.url), 'utf8');
    const handler = source.slice(source.indexOf('const handleCreateUser ='), source.indexOf('const handleToggleStatus ='));
    const context = vm.createContext({ form, passwordError,
        toast: { warning: message => warnings.push(message) },
        createUserMutation: { mutate: payload => sent.push(payload) },
    });
    vm.runInContext(handler + '\nglobalThis.submit = handleCreateUser;', context);
    context.submit({ preventDefault() {} });
    assert.equal(sent.length, 1);
    assert.equal(sent[0].password, ' Password123 ');
    assert.equal(sent[0].username, 'warehouse');
    form.password = 'weak';
    context.submit({ preventDefault() {} });
    assert.equal(sent.length, 1);
    assert.equal(warnings.length, 1);
});
