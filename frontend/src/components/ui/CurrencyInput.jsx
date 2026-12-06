import React, { useRef, useState } from "react";

export function parseVndInteger(rawValue) {
  if (typeof rawValue === "number") {
    if (!Number.isFinite(rawValue) || rawValue < 0) return 0;
    return Math.trunc(rawValue);
  }
  const digits = String(rawValue ?? "").replace(/\D/g, "");
  if (!digits) return 0;
  const parsed = Number.parseInt(digits, 10);
  if (!Number.isFinite(parsed) || parsed < 0) return 0;
  return parsed;
}

export function formatVndInteger(value) {
  if (value === null || value === undefined || value === "") return "";
  const numeric = parseVndInteger(value);
  return String(numeric).replace(/\B(?=(\d{3})+(?!\d))/g, ".");
}

export default function CurrencyInput({
  value = 0,
  onChange,
  onBlur,
  onFocus,
  className = "",
  placeholder = "0",
  disabled = false,
  id,
  name,
  "aria-label": ariaLabel,
}) {
  const inputRef = useRef(null);
  const [isFocused, setIsFocused] = useState(false);
  const [isClearedWhileEditing, setIsClearedWhileEditing] = useState(false);

  const displayValue =
    isFocused && isClearedWhileEditing
      ? ""
      : formatVndInteger(value === "" ? 0 : value);

  const handleChange = (event) => {
    const el = event.target;
    const raw = el.value;
    const selectionStart = el.selectionStart ?? raw.length;
    const digitsBeforeCursor = raw.slice(0, selectionStart).replace(/\D/g, "").length;

    const digitsOnly = raw.replace(/\D/g, "");
    if (digitsOnly === "") {
      setIsClearedWhileEditing(true);
      onChange?.(0);
      return;
    }

    setIsClearedWhileEditing(false);
    const numeric = parseVndInteger(digitsOnly);
    const formatted = formatVndInteger(numeric);
    onChange?.(numeric);

    // Giữ đúng vị trí con trỏ theo số lượng chữ số đứng trước nó
    requestAnimationFrame(() => {
      const node = inputRef.current;
      if (!node || document.activeElement !== node) return;
      if (digitsBeforeCursor === 0) {
        node.setSelectionRange(0, 0);
        return;
      }
      let digitCount = 0;
      let nextPos = formatted.length;
      for (let i = 0; i < formatted.length; i++) {
        if (/\d/.test(formatted[i])) {
          digitCount++;
        }
        if (digitCount >= digitsBeforeCursor) {
          nextPos = i + 1;
          break;
        }
      }
      node.setSelectionRange(nextPos, nextPos);
    });
  };

  const handleFocus = (event) => {
    setIsFocused(true);
    setIsClearedWhileEditing(false);
    if (parseVndInteger(value) === 0) {
      requestAnimationFrame(() => event.target?.select?.());
    }
    onFocus?.(event);
  };

  const handleBlur = (event) => {
    setIsFocused(false);
    setIsClearedWhileEditing(false);
    const normalized = parseVndInteger(value);
    onChange?.(normalized);
    onBlur?.(event, normalized);
  };

  return (
    <input
      ref={inputRef}
      id={id}
      name={name}
      type="text"
      inputMode="numeric"
      autoComplete="off"
      aria-label={ariaLabel}
      disabled={disabled}
      value={displayValue}
      placeholder={placeholder}
      onChange={handleChange}
      onFocus={handleFocus}
      onBlur={handleBlur}
      className={`h-10 w-full min-w-0 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-sm text-slate-900 tabular-nums transition-colors outline-none placeholder:text-slate-400 focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 disabled:pointer-events-none disabled:cursor-not-allowed disabled:bg-slate-100 disabled:opacity-60 ${className}`}
    />
  );
}
