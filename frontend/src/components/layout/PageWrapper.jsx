import { motion as Motion } from "framer-motion";
import { cn } from "@/lib/utils";

export default function PageWrapper({ children, className = "" }) {
  return (
    <Motion.div
      initial={{ opacity: 0, y: 4 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.14, ease: "easeOut" }}
      className={cn("w-full transform-gpu", className)}
    >
      {children}
    </Motion.div>
  );
}
