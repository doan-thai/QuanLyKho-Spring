import React, { useRef } from "react";
import { useReactToPrint } from "react-to-print";
import { Printer } from "lucide-react";
import StockTicketTemplate from "../../components/print/StockTicketTemplate";

export default function PrintActionButton({
  ticketData,
  type = "OUT",
  className = "",
}) {
  const printRef = useRef(null);

  const handlePrint = useReactToPrint({
    contentRef: printRef,
    documentTitle: `Phieu_${type === "OUT" ? "Xuat" : "Nhap"}_${ticketData?.code || "Lich_Su"}`,
  });

  return (
    <>
      <button
        type="button"
        onClick={handlePrint}
        title="In phiếu này"
        className={`inline-flex items-center justify-center gap-1.5 text-slate-600 hover:text-primary transition-colors ${className}`}
      >
        <Printer size={15} />
        <span>In phiếu</span>
      </button>

      <div className="hidden">
        <StockTicketTemplate
          ref={printRef}
          type={type}
          ticketData={ticketData}
        />
      </div>
    </>
  );
}
