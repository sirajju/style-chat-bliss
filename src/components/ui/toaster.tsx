import { useToast } from "@/hooks/use-toast"
import {
  Toast,
  ToastClose,
  ToastDescription,
  ToastProvider,
  ToastTitle,
  ToastViewport,
} from "@/components/ui/toast"

export function Toaster() {
  const { toasts } = useToast()

  return (
    <ToastProvider>
      {toasts.map(function ({ id, title, description, action, onSelect, selectLabel, ...props }) {
        const body = (
          <>
            {title && <ToastTitle>{title}</ToastTitle>}
            {description && (
              <ToastDescription>{description}</ToastDescription>
            )}
          </>
        )
        return (
          <Toast key={id} {...props}>
            {onSelect ? (
              <button
                type="button"
                aria-label={selectLabel}
                onClick={() => {
                  onSelect()
                  props.onOpenChange?.(false)
                }}
                className="grid min-w-0 flex-1 cursor-pointer gap-0.5 rounded-lg px-1 py-0.5 text-left break-words transition-colors hover:bg-accent/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
              >
                {body}
              </button>
            ) : (
              <div className="grid min-w-0 flex-1 gap-0.5 break-words">
                {body}
              </div>
            )}
            {action}
            <ToastClose />
          </Toast>
        )
      })}
      <ToastViewport />
    </ToastProvider>
  )
}
