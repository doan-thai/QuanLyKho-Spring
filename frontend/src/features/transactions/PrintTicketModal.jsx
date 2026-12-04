import React, { useRef } from "react";
import { useReactToPrint } from "react-to-print";
import { CheckCircle2, Printer } from "lucide-react";
import Modal from "../../components/ui/Modal";
import StockTicketTemplate from "../../components/print/StockTicketTemplate";

export default function PrintTicketModal({
  isOpen,
  onClose,
  ticketData,
  type,
}) {
  const printRef = useRef(null);

  const handlePrint = useReactToPrint({
    contentRef: printRef,
    documentTitle: `Phieu_${type === "OUT" ? "Xuat" : "Nhap"}_${ticketData?.code || "Kho"}`,
  });

  if (!isOpen || !ticketData) return null;

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title="Hoàn tất giao dịch"
      maxWidth="max-w-md"
    >
      <div className="flex flex-col items-center text-center gap-4 py-2">
        <div className="w-16 h-16 bg-emerald-50 text-emerald-600 rounded-full flex items-center justify-center">
          <CheckCircle2 size={36} />
        </div>
        <div>
          <h4 className="text-lg font-bold text-slate-900">
            Đã lưu phiếu {ticketData.code}
          </h4>
          <p className="text-sm text-slate-500 mt-1">
            Giao dịch đã được ghi nhận vào kho. Bạn có muốn in hoặc xuất PDF
            phiếu này?
          </p>
        </div>

        <div className="flex gap-3 w-full pt-2">
          <button
            type="button"
            onClick={onClose}
            className="flex-1 h-10 px-4 bg-slate-100 hover:bg-slate-200 text-slate-700 text-sm font-semibold rounded-xl transition-colors"
          >
            Đóng & Tạo mới
          </button>
          <button
            type="button"
            onClick={handlePrint}
            className="flex-1 h-10 px-4 bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold rounded-xl shadow-sm transition-colors inline-flex items-center justify-center gap-2"
          >
            <Printer size={16} /> In phiếu
          </button>
        </div>

        <div className="hidden">
          <StockTicketTemplate
            ref={printRef}
            type={type}
            ticketData={ticketData}
          />
        </div>
      </div>
    </Modal>
  );
}
