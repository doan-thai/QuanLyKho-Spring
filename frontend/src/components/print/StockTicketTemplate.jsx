import React, { forwardRef } from "react";
import { numberToVietnameseWords } from "../../lib/numberToVietnameseWords";
import {
  formatCreatorLabel,
  formatVietnamDateTime,
} from "../../lib/formatters";

function formatNumberVi(value) {
  const num = Number(value || 0);
  if (!Number.isFinite(num)) return "0";
  return Math.round(num).toLocaleString("vi-VN");
}

const StockTicketTemplate = forwardRef(
  ({ ticketData, type = "OUT" }, ref) => {
    if (!ticketData) return null;

    const isOut = type === "OUT";
    const items = Array.isArray(ticketData.items) ? ticketData.items : [];
    const creatorDisplay = formatCreatorLabel(
      ticketData.createdBy,
      ticketData.createdById
    );
    const formattedDate = formatVietnamDateTime(
      ticketData.date || new Date(),
      { includeSeconds: false }
    );

    const normalizedItems = items.map((item) => {
      const qty = Math.max(0, Number(item.quantity || 0));
      const unitPrice = Math.max(
        0,
        Number(
          item.unitPrice ?? item.importPrice ?? item.exportPrice ?? item.price ?? 0
        )
      );
      return {
        ...item,
        qty,
        unitPrice,
        lineTotal: qty * unitPrice,
      };
    });

    const totalQuantity = normalizedItems.reduce((sum, i) => sum + i.qty, 0);
    const totalAmount = normalizedItems.reduce(
      (sum, i) => sum + i.lineTotal,
      0
    );
    const amountInWords = numberToVietnameseWords(totalAmount);

    return (
      <div
        ref={ref}
        className="print-ticket-page p-8 bg-white text-black w-[794px] mx-auto text-[13px] leading-relaxed"
      >
        {/* Header */}
        <div className="flex justify-between items-start gap-6 border-b-2 border-black pb-4 mb-5">
          <div>
            <h2 className="text-lg font-black tracking-tight uppercase">
              SYNCSTOCK — HỆ THỐNG QUẢN LÝ KHO
            </h2>
            <p className="text-xs text-neutral-700 mt-1">
              Bộ phận: Quản lý Kho vận &amp; Điều phối Hàng hóa
            </p>
            <p className="text-xs mt-1">
              <strong>Người lập phiếu:</strong> {creatorDisplay}
            </p>
          </div>
          <div className="text-right shrink-0">
            <h1 className="text-2xl font-black uppercase tracking-wide">
              {isOut ? "PHIẾU XUẤT KHO" : "PHIẾU NHẬP KHO"}
            </h1>
            <p className="text-xs italic mt-1">
              Ngày lập: {formattedDate}
            </p>
            <p className="text-xs font-bold mt-0.5">
              Mã phiếu: {ticketData.code || "—"}
            </p>
          </div>
        </div>

        {/* Partner & Note */}
        <div className="mb-5 space-y-1.5 text-[13px]">
          <p>
            <strong>
              {isOut ? "Khách hàng / Dự án:" : "Nhà cung cấp:"}
            </strong>{" "}
            {ticketData.partnerName || (isOut ? "Khách lẻ" : "Không rõ")}
          </p>
          {!isOut && (ticketData.partnerPhone || ticketData.partnerAddress) && (
            <p className="text-xs text-neutral-800">
              {ticketData.partnerPhone && (
                <span>
                  <strong>Điện thoại:</strong> {ticketData.partnerPhone}
                </span>
              )}
              {ticketData.partnerPhone && ticketData.partnerAddress && "  |  "}
              {ticketData.partnerAddress && (
                <span>
                  <strong>Địa chỉ:</strong> {ticketData.partnerAddress}
                </span>
              )}
            </p>
          )}
          <p>
            <strong>
              {isOut ? "Ghi chú / Lý do xuất:" : "Ghi chú:"}
            </strong>{" "}
            {ticketData.note || ticketData.reason || "—"}
          </p>
        </div>

        {/* 7-column Detail Table */}
        <table className="w-full text-left border-collapse border border-black mb-4 text-xs">
          <thead>
            <tr className="bg-neutral-100">
              <th className="border border-black px-2 py-2 text-center w-10">
                STT
              </th>
              <th className="border border-black px-2 py-2 w-20">Mã SP</th>
              <th className="border border-black px-2 py-2">Tên sản phẩm</th>
              <th className="border border-black px-2 py-2 text-center w-16">
                ĐVT
              </th>
              <th className="border border-black px-2 py-2 text-right w-20">
                Số lượng
              </th>
              <th className="border border-black px-2 py-2 text-right w-28">
                Đơn giá (đ)
              </th>
              <th className="border border-black px-2 py-2 text-right w-32">
                Thành tiền (đ)
              </th>
            </tr>
          </thead>
          <tbody>
            {normalizedItems.map((item, index) => (
              <tr key={item.productId ?? index}>
                <td className="border border-black px-2 py-1.5 text-center tabular-nums">
                  {index + 1}
                </td>
                <td className="border border-black px-2 py-1.5 font-mono">
                  {item.sku || `SP-${item.productId}`}
                </td>
                <td className="border border-black px-2 py-1.5 font-medium">
                  {item.name || "—"}
                </td>
                <td className="border border-black px-2 py-1.5 text-center">
                  {item.unit || "—"}
                </td>
                <td className="border border-black px-2 py-1.5 text-right tabular-nums">
                  {formatNumberVi(item.qty)}
                </td>
                <td className="border border-black px-2 py-1.5 text-right tabular-nums">
                  {formatNumberVi(item.unitPrice)}
                </td>
                <td className="border border-black px-2 py-1.5 text-right font-semibold tabular-nums">
                  {formatNumberVi(item.lineTotal)}
                </td>
              </tr>
            ))}
          </tbody>
          <tfoot>
            <tr className="bg-neutral-50 font-bold">
              <td
                colSpan={4}
                className="border border-black px-2 py-2 text-right uppercase"
              >
                Tổng cộng
              </td>
              <td className="border border-black px-2 py-2 text-right tabular-nums">
                {formatNumberVi(totalQuantity)}
              </td>
              <td className="border border-black px-2 py-2" />
              <td className="border border-black px-2 py-2 text-right tabular-nums">
                {formatNumberVi(totalAmount)} đ
              </td>
            </tr>
          </tfoot>
        </table>

        {/* Amount in words */}
        <p className="text-[13px] mb-10">
          <strong>Tổng số tiền (viết bằng chữ):</strong>{" "}
          <span className="italic">{amountInWords}.</span>
        </p>

        {/* Signatures */}
        <div className="print-signature-block grid grid-cols-3 gap-6 text-center mt-8">
          <div>
            <p className="font-bold">Người lập phiếu</p>
            <p className="italic text-xs text-neutral-700">(Ký, ghi rõ họ tên)</p>
            <div className="h-16" />
            {creatorDisplay !== "—" && (
              <p className="font-semibold text-xs">{creatorDisplay}</p>
            )}
          </div>
          <div>
            <p className="font-bold">
              {isOut ? "Người nhận hàng" : "Người giao hàng"}
            </p>
            <p className="italic text-xs text-neutral-700">(Ký, ghi rõ họ tên)</p>
            <div className="h-16" />
          </div>
          <div>
            <p className="font-bold">Thủ kho</p>
            <p className="italic text-xs text-neutral-700">(Ký, ghi rõ họ tên)</p>
            <div className="h-16" />
          </div>
        </div>
      </div>
    );
  }
);

StockTicketTemplate.displayName = "StockTicketTemplate";

export default StockTicketTemplate;
