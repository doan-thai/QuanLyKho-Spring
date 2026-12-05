import React from "react";
import { cn } from "@/lib/utils";

export function Skeleton({ className = "" }) {
  return (
    <div
      aria-hidden="true"
      className={cn("animate-pulse rounded-xl bg-slate-200/75", className)}
    />
  );
}

const WIDTH_PATTERN = ["w-4/5", "w-3/5", "w-2/3", "w-1/2", "w-3/4", "w-1/3"];

export function TableRowsSkeleton({ rows = 6, columns = 5 }) {
  return (
    <>
      {Array.from({ length: rows }, (_, rowIdx) => (
        <tr key={`skeleton-row-${rowIdx}`} className="border-b border-slate-100">
          {Array.from({ length: columns }, (__, colIdx) => {
            const widthClass = WIDTH_PATTERN[(rowIdx + colIdx) % WIDTH_PATTERN.length];
            return (
              <td key={`skeleton-cell-${rowIdx}-${colIdx}`} className="px-6 py-4">
                <Skeleton className={cn("h-4 rounded-lg", widthClass)} />
              </td>
            );
          })}
        </tr>
      ))}
    </>
  );
}
