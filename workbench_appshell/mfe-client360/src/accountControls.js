export const CONTROL_FIELDS = [
  ["Position account", "positionAccount"],
  ["Margin indicator", "marginIndicator"],
  ["Master account", "masterAccount"],
  ["Acts as principal", "actsAsPrincipal"],
  ["Institutional account", "institutionalAccount"],
  ["Account Segregation Code", "accountSegregationCode"],
  ["Special indicator 1", "specialIndicator1"],
  ["Special indicator 2", "specialIndicator2"],
];

export function controlValue(data, key) {
  return key === "accountSegregationCode" && data?.accountSegregationAvailable === false
    ? "Unavailable" : data?.[key];
}
