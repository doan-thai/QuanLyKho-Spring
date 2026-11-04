export function passwordError(password) {
    if (password.length < 8 || password.length > 100) {
        return 'Mật khẩu phải từ 8 đến 100 ký tự';
    }
    if (new TextEncoder().encode(password).length > 72) {
        return 'Mật khẩu không được vượt quá 72 byte UTF-8';
    }
    if (!/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)[^\r\n\u0085\u2028\u2029]*$/.test(password)) {
        return 'Mật khẩu phải chứa ít nhất một chữ hoa, một chữ thường và một chữ số';
    }
    return null;
}
