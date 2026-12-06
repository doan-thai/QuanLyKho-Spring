import React, { useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { Check, ChevronDown, Plus } from "lucide-react";

const normalizeText = (value) =>
  String(value || "")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .trim()
    .toLowerCase();

export default function CreatableCombobox({
  id,
  value = "",
  onChange,
  options = [],
  placeholder = "Chọn hoặc nhập giá trị...",
  maxLength,
  disabled = false,
  className = "",
}) {
  const containerRef = useRef(null);
  const inputRef = useRef(null);
  const dropdownRef = useRef(null);

  const [isOpen, setIsOpen] = useState(false);
  const [hasTyped, setHasTyped] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const [coords, setCoords] = useState({
    top: 0,
    left: 0,
    width: 0,
    openUpward: false,
  });

  const cleanOptions = useMemo(() => {
    const map = new Map();
    if (Array.isArray(options)) {
      for (const opt of options) {
        const str = typeof opt === "string" ? opt.trim() : "";
        if (str && !map.has(str.toLowerCase())) {
          map.set(str.toLowerCase(), str);
        }
      }
    }
    return Array.from(map.values());
  }, [options]);

  const currentStr = String(value ?? "");
  const trimmedInput = currentStr.trim();
  const normalizedInput = normalizeText(trimmedInput);

  const filteredOptions = useMemo(() => {
    if (!hasTyped || !normalizedInput) {
      return cleanOptions;
    }
    return cleanOptions.filter((opt) =>
      normalizeText(opt).includes(normalizedInput)
    );
  }, [cleanOptions, hasTyped, normalizedInput]);

  const hasExactMatch = useMemo(() => {
    if (!trimmedInput) return true;
    return cleanOptions.some(
      (opt) => opt.trim().toLowerCase() === trimmedInput.toLowerCase()
    );
  }, [cleanOptions, trimmedInput]);

  const showCreateOption = Boolean(trimmedInput) && !hasExactMatch;
  const totalItems = filteredOptions.length + (showCreateOption ? 1 : 0);

  const updateDropdownPosition = () => {
    const el = containerRef.current;
    if (!el) return;
    const rect = el.getBoundingClientRect();
    const estimatedHeight = 240;
    const spaceBelow = window.innerHeight - rect.bottom;
    const openUpward = spaceBelow < estimatedHeight && rect.top > estimatedHeight;
    setCoords({
      top: openUpward ? rect.top - 6 : rect.bottom + 6,
      left: rect.left,
      width: rect.width,
      openUpward,
    });
  };

  useEffect(() => {
    if (!isOpen) return;
    updateDropdownPosition();

    const handleScrollOrResize = () => updateDropdownPosition();
    const handlePointerDown = (event) => {
      if (
        containerRef.current?.contains(event.target) ||
        dropdownRef.current?.contains(event.target)
      ) {
        return;
      }
      setIsOpen(false);
      setHasTyped(false);
    };

    window.addEventListener("scroll", handleScrollOrResize, true);
    window.addEventListener("resize", handleScrollOrResize);
    document.addEventListener("mousedown", handlePointerDown);

    return () => {
      window.removeEventListener("scroll", handleScrollOrResize, true);
      window.removeEventListener("resize", handleScrollOrResize);
      document.removeEventListener("mousedown", handlePointerDown);
    };
  }, [isOpen]);

  const openMenu = () => {
    if (disabled) return;
    updateDropdownPosition();
    setIsOpen(true);
    setHasTyped(false);
    setActiveIndex(-1);
  };

  const selectOption = (selected) => {
    onChange?.(selected);
    setIsOpen(false);
    setHasTyped(false);
    setActiveIndex(-1);
  };

  const handleKeyDown = (event) => {
    if (!isOpen && (event.key === "ArrowDown" || event.key === "ArrowUp")) {
      event.preventDefault();
      openMenu();
      return;
    }

    if (!isOpen) return;

    if (event.key === "ArrowDown") {
      event.preventDefault();
      setActiveIndex((prev) =>
        totalItems > 0 ? (prev + 1) % totalItems : -1
      );
    } else if (event.key === "ArrowUp") {
      event.preventDefault();
      setActiveIndex((prev) =>
        totalItems > 0 ? (prev <= 0 ? totalItems - 1 : prev - 1) : -1
      );
    } else if (event.key === "Enter" && activeIndex >= 0) {
      event.preventDefault();
      if (activeIndex < filteredOptions.length) {
        selectOption(filteredOptions[activeIndex]);
      } else if (showCreateOption) {
        selectOption(trimmedInput);
      }
    } else if (event.key === "Escape") {
      event.stopPropagation();
      setIsOpen(false);
      setHasTyped(false);
    }
  };

  return (
    <div ref={containerRef} className="relative">
      <input
        ref={inputRef}
        id={id}
        type="text"
        role="combobox"
        aria-expanded={isOpen}
        aria-autocomplete="list"
        autoComplete="off"
        disabled={disabled}
        maxLength={maxLength}
        value={currentStr}
        placeholder={placeholder}
        onFocus={openMenu}
        onClick={() => {
          if (!isOpen) openMenu();
        }}
        onChange={(e) => {
          onChange?.(e.target.value);
          if (!isOpen) {
            updateDropdownPosition();
            setIsOpen(true);
          }
          setHasTyped(true);
          setActiveIndex(-1);
        }}
        onKeyDown={handleKeyDown}
        className={`w-full h-10 pl-3.5 pr-9 border border-slate-200 bg-white rounded-xl text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-600/15 transition-colors disabled:bg-slate-100 disabled:opacity-60 ${className}`}
      />
      <button
        type="button"
        tabIndex={-1}
        disabled={disabled}
        aria-label="Mở danh sách gợi ý"
        onClick={() => {
          if (isOpen) {
            setIsOpen(false);
            setHasTyped(false);
          } else {
            openMenu();
            inputRef.current?.focus();
          }
        }}
        className="absolute right-1.5 top-1/2 -translate-y-1/2 p-1.5 rounded-lg text-slate-400 hover:text-slate-600 transition-colors"
      >
        <ChevronDown
          size={15}
          className={`transition-transform duration-150 ${isOpen ? "rotate-180" : ""}`}
        />
      </button>

      {isOpen &&
        typeof document !== "undefined" &&
        createPortal(
          <div
            ref={dropdownRef}
            role="listbox"
            style={{
              position: "fixed",
              top: coords.top,
              left: coords.left,
              width: coords.width,
              transform: coords.openUpward ? "translateY(-100%)" : "none",
            }}
            className="z-[70] max-h-60 overflow-y-auto rounded-xl border border-slate-200 bg-white p-1.5 shadow-xl"
          >
            {filteredOptions.length === 0 && !showCreateOption ? (
              <div className="px-3 py-2 text-xs text-slate-400">
                Chưa có gợi ý. Nhập giá trị mới để sử dụng.
              </div>
            ) : (
              <>
                {filteredOptions.map((option, idx) => {
                  const isSelected =
                    option.trim().toLowerCase() === trimmedInput.toLowerCase();
                  const isHighlighted = idx === activeIndex;
                  return (
                    <button
                      key={option}
                      type="button"
                      role="option"
                      aria-selected={isSelected}
                      onMouseDown={(e) => e.preventDefault()}
                      onClick={() => selectOption(option)}
                      className={`w-full flex items-center justify-between gap-2 px-3 py-2 rounded-lg text-left text-sm transition-colors ${
                        isHighlighted
                          ? "bg-blue-50 text-blue-700"
                          : isSelected
                            ? "bg-slate-50 font-semibold text-blue-700"
                            : "text-slate-700 hover:bg-slate-50"
                      }`}
                    >
                      <span className="truncate">{option}</span>
                      {isSelected && (
                        <Check size={14} className="text-blue-600 shrink-0" />
                      )}
                    </button>
                  );
                })}

                {showCreateOption && (
                  <button
                    type="button"
                    role="option"
                    aria-selected={false}
                    onMouseDown={(e) => e.preventDefault()}
                    onClick={() => selectOption(trimmedInput)}
                    className={`w-full flex items-center gap-2 px-3 py-2 mt-0.5 rounded-lg text-left text-sm font-semibold transition-colors border-t border-slate-100 ${
                      activeIndex === filteredOptions.length
                        ? "bg-blue-50 text-blue-700"
                        : "text-blue-600 hover:bg-blue-50/70"
                    }`}
                  >
                    <Plus size={14} className="shrink-0" />
                    <span className="truncate">
                      Sử dụng &ldquo;{trimmedInput}&rdquo;
                    </span>
                  </button>
                )}
              </>
            )}
          </div>,
          document.body
        )}
    </div>
  );
}
