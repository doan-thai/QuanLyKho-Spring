import React, { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { motion } from 'framer-motion';
import { ArrowDownLeft, ArrowUpRight, DownloadCloud, Loader2, RefreshCw, Search } from 'lucide-react';
import { reportService } from '../../services/reportService';
import { toast } from 'sonner';

// Hàm lấy ngày theo định dạng YYYY-MM-DD từ giờ địa phương
const toLocalDateStr = (d) => {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
};

const getDefaultDateRange = () => {
  const today = new Date();
  const firstDay = new Date(today.getFullYear(), today.getMonth(), 1);
  return { from: toLocalDateStr(firstDay), to: toLocalDateStr(today) };
};

export default function Reports() {
  const [dateRange, setDateRange] = useState(getDefaultDateRange);
  const [fileFormat, setFileFormat] = useState('xlsx');
  const [downloadingId, setDownloadingId] = useState(null);
  const [searchTerm, setSearchTerm] = useState('');
  const [activeLogType, setActiveLogType] = useState('ALL');

  const reportTypes = [
    { id: 'inventory', title: 'Báo cáo tồn kho tổng thể', desc: 'Chi tiết số lượng tồn và cảnh báo thiếu hàng.', icon: 'inventory_2' },
    { id: 'inward', title: 'Báo cáo nhập kho định kỳ', desc: 'Chi tiết các dòng hàng nhập trong kỳ.', icon: 'input' },
    { id: 'outward', title: 'Phân tích lưu lượng xuất kho', desc: 'Chi tiết các dòng hàng xuất trong kỳ.', icon: 'output' },
  ];

  const { data: business, isPending: businessPending, isError: businessError } = useQuery({
    queryKey: ['report-business', dateRange.from, dateRange.to],
    queryFn: async () => {
      const response = await reportService.getBusinessReport({ ...dateRange, top: 5 });
      return response.data;
    }
  });
  const formatValue = (value) => new Intl.NumberFormat('vi-VN', {
    style: 'currency', currency: 'VND', maximumFractionDigits: 2
  }).format(value);

  const { data: transactions = [], isLoading } = useQuery({
    queryKey: ['report-transactions', dateRange.from, dateRange.to],
    queryFn: async () => {
      const response = await reportService.getTransactions({
        from: dateRange.from,
        to: dateRange.to,
        limit: 500
      });
      return Array.isArray(response?.data) ? response.data : [];
    }
  });

  const filteredLogs = useMemo(() => {
    const keyword = searchTerm.trim().toLowerCase();

    return transactions.filter((transaction) => {
      const rawType = String(transaction.type || transaction.transactionType || '').toUpperCase();
      const txType = rawType.includes('IMPORT') || rawType.includes('IN') || rawType.includes('NHAP') ? 'IN' : 'OUT';

      const matchesType = activeLogType === 'ALL' || txType === activeLogType;

      const matchesSearch =
        keyword === '' ||
        String(transaction.id || '').includes(keyword) ||
        String(transaction.productName || '').toLowerCase().includes(keyword) ||
        String(transaction.note || '').toLowerCase().includes(keyword);

      return matchesType && matchesSearch;
    });
  }, [transactions, searchTerm, activeLogType]);

  const handleRefresh = () => {
    setDateRange(getDefaultDateRange());
    setFileFormat('xlsx');
    setSearchTerm('');
    setActiveLogType('ALL');
    toast.success('Đã làm mới bộ lọc');
  };

  const handleDownload = async (reportId) => {
    const defaultName = `Bao_cao_${reportId}_${Date.now()}`;

    const triggerDownload = (blobData, extension) => {
      const url = window.URL.createObjectURL(new Blob([blobData]));
      const link = document.createElement('a');
      link.href = url;
      link.setAttribute('download', `${defaultName}.${extension}`);
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.URL.revokeObjectURL(url);
    };

    try {
      setDownloadingId(reportId);
      toast.info('Hệ thống đang trích xuất dữ liệu');

      const response = await reportService.exportExcel({
        from: dateRange.from,
        to: dateRange.to,
        reportType: reportId,
        format: fileFormat,
      });
      triggerDownload(response.data, fileFormat);
      toast.success('Tải báo cáo thành công');
    } catch {
      try {
        const fallback = await reportService.exportFallbackCsv({
          from: dateRange.from,
          to: dateRange.to,
          reportType: reportId,
        });
        triggerDownload(fallback.blob, fallback.extension || 'csv');
        toast.success('Report Service chưa sẵn sàng, đã tải bản CSV dự phòng');
      } catch {
        toast.error('Không thể tải báo cáo. Vui lòng kiểm tra Report Service');
      }
    } finally {
      setDownloadingId(null);
    }
  };

  return (
    <motion.div initial={{ opacity: 0 }} animate={{ opacity: 1 }} className="w-full">
      <div className="mb-10">
        <h2 className="text-4xl font-black text-slate-900 mb-3 uppercase tracking-tight">Báo cáo</h2>
        <p className="text-slate-500 font-medium">Một màn hình cho cả xuất báo cáo và tra cứu logs nhập xuất.</p>
      </div>

      <div className="bg-white p-6 rounded-3xl mb-8 flex flex-col md:flex-row items-center gap-6 border border-slate-200 shadow-sm">
        <div className="flex-1 w-full space-y-2">
          <label className="text-[10px] font-black uppercase text-slate-400">Khoảng thời gian</label>
          <div className="flex items-center gap-3">
            <input 
              type="date" value={dateRange.from} 
              onChange={e => setDateRange({...dateRange, from: e.target.value})}
              className="bg-slate-50 border border-slate-200 rounded-xl px-4 py-2 font-bold text-slate-700 outline-none w-full" 
            />
            <span className="font-bold text-slate-300">→</span>
            <input 
              type="date" value={dateRange.to} 
              onChange={e => setDateRange({...dateRange, to: e.target.value})}
              className="bg-slate-50 border border-slate-200 rounded-xl px-4 py-2 font-bold text-slate-700 outline-none w-full" 
            />
          </div>
        </div>
        <div className="w-full md:w-64 space-y-2">
          <label className="text-[10px] font-black uppercase text-slate-400">Định dạng</label>
          <select 
            value={fileFormat} onChange={e => setFileFormat(e.target.value)}
            className="bg-slate-50 border border-slate-200 rounded-xl px-4 py-3 font-bold text-slate-700 outline-none w-full appearance-none cursor-pointer"
          >
            <option value="xlsx">Tệp Excel (.xlsx)</option>
            <option value="csv">Tệp CSV (phân tách dấu phẩy)</option>
          </select>
        </div>
        <button 
          onClick={handleRefresh}
          className="bg-slate-900 text-white px-8 py-4 rounded-xl font-black flex items-center gap-3 hover:bg-blue-700 transition-all shadow-md"
        >
          <RefreshCw size={18} /> LÀM MỚI
        </button>
      </div>

      <section className="bg-white p-6 rounded-3xl border border-slate-200 mb-8" aria-label="Giá trị nhập xuất trong kỳ">
        <h3 className="text-xl font-bold mb-2">Giá trị nhập/xuất trong kỳ</h3>
        <p className="text-sm text-slate-500 mb-4">Chênh lệch giá trị xuất − nhập không phải lợi nhuận. Xuất kho không mặc định là bán hàng. Số dòng không phải số phiếu.</p>
        {businessPending ? <p role="status">Đang tải tổng hợp...</p> : businessError ? (
          <p role="alert">Không thể tải tổng hợp nhập/xuất. Vui lòng thử lại.</p>
        ) : business && <>
          <dl className="grid grid-cols-1 md:grid-cols-3 gap-4">
            {[
              ['Giá trị nhập', formatValue(business.totalCost)],
              ['Giá trị xuất', formatValue(business.totalRevenue)],
              ['Chênh lệch xuất − nhập', formatValue(business.grossProfit)],
              ['Số dòng nhập', business.totalImportCount],
              ['Số dòng xuất', business.totalExportCount],
            ].map(([label, value]) => <div key={label}><dt className="text-sm text-slate-500">{label}</dt><dd className="font-bold text-lg">{value}</dd></div>)}
          </dl>
          <h4 className="font-bold mt-6 mb-2">Mặt hàng xuất nhiều</h4>
          {business.topSellingProducts.length === 0 ? <p>Không có dòng xuất trong kỳ.</p> : (
            <ul className="space-y-2">{business.topSellingProducts.map((item) => (
              <li key={item.productId}>{item.productName}: {item.quantitySold} — Giá trị xuất: {formatValue(item.totalRevenue)}</li>
            ))}</ul>
          )}
        </>}
      </section>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
        {reportTypes.map((report, index) => (
          <motion.div 
            key={report.id} 
            transition={{ delay: index * 0.1 }}
            className="bg-white p-8 rounded-3xl border border-slate-200 group hover:shadow-xl transition-all"
          >
            <div className="w-14 h-14 bg-blue-50 rounded-2xl flex items-center justify-center text-blue-700 mb-6 group-hover:bg-blue-700 group-hover:text-white transition-colors">
              <span className="material-symbols-outlined text-3xl">{report.icon}</span>
            </div>
            <h3 className="text-xl font-black text-slate-900 mb-2">{report.title}</h3>
            <p className="text-sm text-slate-500 font-medium mb-8 leading-relaxed">{report.desc}</p>
            <button 
              onClick={() => handleDownload(report.id)}
              disabled={downloadingId === report.id}
              className="flex items-center gap-3 bg-blue-50 text-blue-700 px-6 py-3 rounded-xl font-black text-xs uppercase hover:bg-blue-600 hover:text-white transition-all shadow-sm"
            >
              <DownloadCloud size={18} /> {downloadingId === report.id ? 'ĐANG TẢI...' : `TẢI XUỐNG BẢN ${fileFormat.toUpperCase()}`}
            </button>
          </motion.div>
        ))}
      </div>
    </motion.div>
  );
}
