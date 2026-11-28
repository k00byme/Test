// Exact SVG fragments and class table from:
// Chess.com Coach Icons (Play vs Computer), v2.0.0, Bjorn Nicolaij, MIT.
// Source: https://greasyfork.org/en/scripts/603910-chess-com-coach-icons-play-vs-computer/code
// Kept here verbatim as the source for the Android VectorDrawable conversion.
const ICONS = {
  brilliant: "<g transform=\"translate(8.6 12.6) scale(0.86)\" fill=\"#fff\"><path d=\"M-1.6-7.4h3.2l-.6 9.1h-2z\"/><rect x=\"-1.5\" y=\"3.5\" width=\"3\" height=\"3.2\" rx=\".7\"/></g><g transform=\"translate(15.4 12.6) scale(0.86)\" fill=\"#fff\"><path d=\"M-1.6-7.4h3.2l-.6 9.1h-2z\"/><rect x=\"-1.5\" y=\"3.5\" width=\"3\" height=\"3.2\" rx=\".7\"/></g>",
  great: "<g transform=\"translate(12 12.6) scale(1)\" fill=\"#fff\"><path d=\"M-1.6-7.4h3.2l-.6 9.1h-2z\"/><rect x=\"-1.5\" y=\"3.5\" width=\"3\" height=\"3.2\" rx=\".7\"/></g>",
  best: "<polygon points=\"12.00,5.10 14.00,10.15 19.42,10.49 15.23,13.95 16.58,19.21 12.00,16.30 7.42,19.21 8.77,13.95 4.58,10.49 10.00,10.15\" fill=\"#fff\" stroke=\"#fff\" stroke-width=\"1.5\" stroke-linejoin=\"round\"/>",
  excellent: "<path fill=\"#fff\" transform=\"translate(12 12.2) scale(.62) translate(-12 -11)\" d=\"M1 21h4V9H1v12zm22-11c0-1.1-.9-2-2-2h-6.31l.95-4.57.03-.32c0-.41-.17-.79-.44-1.06L14.17 1 7.59 7.59C7.22 7.95 7 8.45 7 9v10c0 1.1.9 2 2 2h9c.83 0 1.54-.5 1.84-1.22l3.02-7.05c.09-.23.14-.47.14-.73v-2z\"/>",
  good: "<path d=\"M6.9 12.7l3.4 3.4 6.9-7.6\" fill=\"none\" stroke=\"#fff\" stroke-width=\"3.4\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/>",
  book: "<path fill=\"#fff\" d=\"M4 6.6C6.6 5.7 9.5 5.9 11.4 7.4V18C9.5 16.6 6.6 16.3 4 17.2ZM20 6.6C17.4 5.7 14.5 5.9 12.6 7.4V18C14.5 16.6 17.4 16.3 20 17.2Z\"/>",
  inaccuracy: "<g transform=\"translate(8.4 12.684) scale(0.76)\"><path d=\"M-3.6-3.2C-3.6-5.7-1.8-7.3.2-7.3 2.5-7.3 4-5.8 4-3.9 4-.6 0-.9 0 2.2\" fill=\"none\" stroke=\"#fff\" stroke-width=\"3.5\"/><rect x=\"-1.6\" y=\"3.9\" width=\"3.2\" height=\"3.2\" rx=\".7\" fill=\"#fff\"/></g><g transform=\"translate(16.4 12.1) scale(0.82)\" fill=\"#fff\"><path d=\"M-1.6-7.4h3.2l-.6 9.1h-2z\"/><rect x=\"-1.5\" y=\"3.5\" width=\"3\" height=\"3.2\" rx=\".7\"/></g>",
  mistake: "<g transform=\"translate(12 12.855) scale(0.95)\"><path d=\"M-3.6-3.2C-3.6-5.7-1.8-7.3.2-7.3 2.5-7.3 4-5.8 4-3.9 4-.6 0-.9 0 2.2\" fill=\"none\" stroke=\"#fff\" stroke-width=\"3.5\"/><rect x=\"-1.6\" y=\"3.9\" width=\"3.2\" height=\"3.2\" rx=\".7\" fill=\"#fff\"/></g>",
  miss: "<path d=\"M7.5 7.5L16.5 16.5M16.5 7.5L7.5 16.5\" fill=\"none\" stroke=\"#fff\" stroke-width=\"4\"/>",
  blunder: "<g transform=\"translate(8.1 12.684) scale(0.76)\"><path d=\"M-3.6-3.2C-3.6-5.7-1.8-7.3.2-7.3 2.5-7.3 4-5.8 4-3.9 4-.6 0-.9 0 2.2\" fill=\"none\" stroke=\"#fff\" stroke-width=\"3.5\"/><rect x=\"-1.6\" y=\"3.9\" width=\"3.2\" height=\"3.2\" rx=\".7\" fill=\"#fff\"/></g><g transform=\"translate(15.9 12.684) scale(0.76)\"><path d=\"M-3.6-3.2C-3.6-5.7-1.8-7.3.2-7.3 2.5-7.3 4-5.8 4-3.9 4-.6 0-.9 0 2.2\" fill=\"none\" stroke=\"#fff\" stroke-width=\"3.5\"/><rect x=\"-1.6\" y=\"3.9\" width=\"3.2\" height=\"3.2\" rx=\".7\" fill=\"#fff\"/></g>",
  forced: "<path fill=\"#fff\" d=\"M4.9 9.9H12.2V6L19.3 12L12.2 18V14.1H4.9Z\"/>"
};
const CLASSES = {
  brilliant:  { color: '#1baca6', icon: ICONS.brilliant,  tint: true },
  great:      { color: '#749bbf', icon: ICONS.great,      tint: true },
  best:       { color: '#81b64c', icon: ICONS.best,       tint: true },
  excellent:  { color: '#81b64c', icon: ICONS.excellent,  tint: true },
  good:       { color: '#95b776', icon: ICONS.good,       tint: true },
  book:       { color: '#d5a47d', icon: ICONS.book,       tint: true },
  inaccuracy: { color: '#f7c631', icon: ICONS.inaccuracy, tint: true },
  mistake:    { color: '#ffa459', icon: ICONS.mistake,    tint: true },
  miss:       { color: '#ff7769', icon: ICONS.miss,       tint: true },
  blunder:    { color: '#fa412d', icon: ICONS.blunder,    tint: true },
  forced:     { color: '#96af8b', icon: ICONS.forced,     tint: false }
};
