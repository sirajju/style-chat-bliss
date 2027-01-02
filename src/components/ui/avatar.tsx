import * as React from "react"
import { API_BASE } from "@/lib/api-base";
import { withAccount } from "@/lib/accounts";
import * as AvatarPrimitive from "@radix-ui/react-avatar"

import { cn } from "@/lib/utils"

const Avatar = React.forwardRef<
  React.ElementRef<typeof AvatarPrimitive.Root>,
  React.ComponentPropsWithoutRef<typeof AvatarPrimitive.Root>
>(({ className, ...props }, ref) => (
  <AvatarPrimitive.Root
    ref={ref}
    className={cn(
      "relative flex h-10 w-10 shrink-0 overflow-hidden rounded-full",
      className
    )}
    {...props}
  />
))
Avatar.displayName = AvatarPrimitive.Root.displayName

const api = API_BASE

const AvatarImage = React.forwardRef<
  React.ElementRef<typeof AvatarPrimitive.Image>,
  React.ComponentPropsWithoutRef<typeof AvatarPrimitive.Image>
>(({ className, src, ...props }, ref) => (
  <AvatarPrimitive.Image
    src={src?.startsWith("/profile/photos/") || src?.startsWith("/group-photos/") ? withAccount(api + src) : src === "/placeholder.svg" ? undefined : src || undefined}
    ref={ref}
    className={cn("aspect-square h-full w-full object-cover", className)}
    {...props}
  />
))
AvatarImage.displayName = AvatarPrimitive.Image.displayName

// The app's quiet tints (Look.kt): a list has some variety, and a person keeps one colour.
const TINTS = ["#e6edbe #5c6a1f", "#dfe6ea #5b676e", "#e7dfe9 #6d5571", "#e8e2d6 #766343", "#d9e6df #4c6a5a", "#dfe3ea #5a6472"].map(t => t.split(" "))
const words = (node: React.ReactNode): string => typeof node === "string" ? node : Array.isArray(node) ? node.map(words).join("") : ""

const AvatarFallback = React.forwardRef<
  React.ElementRef<typeof AvatarPrimitive.Fallback>,
  React.ComponentPropsWithoutRef<typeof AvatarPrimitive.Fallback> & { /** Picks the tint; otherwise the letters do. */ name?: string }
>(({ className, children, name, style, ...props }, ref) => {
  const letters = words(children).trim()
  const [tint, ink] = TINTS[((name || letters).split("").reduce((sum, char) => (Math.imul(sum, 31) + char.charCodeAt(0)) | 0, 0) & 0x7fffffff) % TINTS.length]
  return <AvatarPrimitive.Fallback
    ref={ref}
    className={cn(
      "bliss-avatar flex h-full w-full items-center justify-center rounded-full font-semibold",
      className
    )}
    style={{ "--tint": tint, "--tint-ink": ink, ...style } as React.CSSProperties}
    {...props}
  >
    {letters ? Array.from(letters).slice(0, 2).join("").toUpperCase() : children}
  </AvatarPrimitive.Fallback>
})
AvatarFallback.displayName = AvatarPrimitive.Fallback.displayName

export { Avatar, AvatarImage, AvatarFallback }
