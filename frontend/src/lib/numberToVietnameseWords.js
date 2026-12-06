const DIGITS = [
  "không",
  "một",
  "hai",
  "ba",
  "bốn",
  "năm",
  "sáu",
  "bảy",
  "tám",
  "chín",
];

const SCALES = ["", "nghìn", "triệu", "tỷ", "nghìn tỷ", "triệu tỷ"];

function readThreeDigits(groupValue, hasHigherGroup) {
  const hundreds = Math.floor(groupValue / 100);
  const tens = Math.floor((groupValue % 100) / 10);
  const ones = groupValue % 10;

  const parts = [];

  if (hundreds > 0 || hasHigherGroup) {
    parts.push(`${DIGITS[hundreds]} trăm`);
  }

  if (tens === 0) {
    if (ones > 0) {
      if (hundreds > 0 || hasHigherGroup) {
        parts.push("linh");
      }
      parts.push(DIGITS[ones]);
    }
  } else if (tens === 1) {
    parts.push("mười");
    if (ones === 5) {
      parts.push("lăm");
    } else if (ones > 0) {
      parts.push(DIGITS[ones]);
    }
  } else {
    parts.push(`${DIGITS[tens]} mươi`);
    if (ones === 1) {
      parts.push("mốt");
    } else if (ones === 4) {
      parts.push("tư");
    } else if (ones === 5) {
      parts.push("lăm");
    } else if (ones > 0) {
      parts.push(DIGITS[ones]);
    }
  }

  return parts.join(" ");
}

export function numberToVietnameseWords(amount) {
  const num = Math.round(Number(amount));
  if (!Number.isFinite(num) || num <= 0) {
    return "Không đồng";
  }

  const groups = [];
  let remaining = num;
  while (remaining > 0) {
    groups.push(remaining % 1000);
    remaining = Math.floor(remaining / 1000);
  }

  const parts = [];
  for (let i = groups.length - 1; i >= 0; i--) {
    const groupValue = groups[i];
    if (groupValue === 0) continue;
    const hasHigherGroup = i < groups.length - 1;
    const groupWords = readThreeDigits(groupValue, hasHigherGroup);
    const scale = SCALES[i] || "";
    parts.push(scale ? `${groupWords} ${scale}` : groupWords);
  }

  const sentence = parts.join(" ").replace(/\s+/g, " ").trim();
  return sentence.charAt(0).toUpperCase() + sentence.slice(1) + " đồng";
}

export default numberToVietnameseWords;
