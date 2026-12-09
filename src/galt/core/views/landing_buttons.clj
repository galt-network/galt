(ns galt.core.views.landing-buttons)

(def primary-cta-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-6" "py-3.5"
   "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed" "text-on-primary" "font-label" "text-label-md"
   "uppercase" "rounded-lg" "transition-colors" "duration-300" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def secondary-cta-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-5" "py-3"
   "bg-surface-container-high" "hover:bg-surface-container-highest" "border"
   "border-border-gold/30" "text-text-primary" "font-label" "text-label-md"
   "uppercase" "rounded-lg" "transition-colors" "duration-300" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def primary-dialog-classes
  ["inline-flex" "items-center" "justify-center" "px-4" "py-2.5" "rounded-lg"
   "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed" "text-on-primary" "font-label"
   "text-label-md" "uppercase" "transition-colors" "duration-150" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def secondary-dialog-classes
  ["inline-flex" "items-center" "justify-center" "px-4" "py-2.5" "rounded-lg"
   "bg-surface-container-high" "hover:bg-surface-container-highest" "border"
   "border-border-gold/30" "text-text-primary" "font-label" "text-label-md"
   "uppercase" "transition-colors" "duration-150" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])
